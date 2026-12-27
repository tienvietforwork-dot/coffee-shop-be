package com.coffeeshop.service;

import com.coffeeshop.entity.Cart;
import com.coffeeshop.entity.Coffee;
import com.coffeeshop.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/** Database is shared with app-stats. Re-check bundle price, schedule and components at checkout. */
@Service @RequiredArgsConstructor
public class BundleCartService {
    private static final long MIN_BUNDLE_COMPONENTS = 2L;
    private static final long MAX_BUNDLE_COMPONENTS = 5L;
    private final JdbcTemplate jdbc;
    private final CoffeeService coffeeService;
    public record Component(long itemId, long coffeeId, String name, int quantity, boolean optional,
                            String choiceGroup, BigDecimal price, boolean available, String categoryType) {}
    public record Bundle(long id, String name, String imageUrl, BigDecimal basePrice, Integer salesLimit, List<Component> components) {}
    public record CartComponent(long coffeeId, String name, int quantity, boolean optional,
                                String choiceGroup, BigDecimal unitPrice) {}
    public record CartBundle(long id, long bundleId, String name, String imageUrl, int quantity, List<Long> selected,
                             List<CartComponent> components, BigDecimal unitPrice, BigDecimal total) {}
    public record Purchase(Bundle bundle, int quantity, List<Long> selected, BigDecimal optionalUnitPrice, BigDecimal unitPrice,
                           List<PricingService.InputLine> lines) {}

    static BigDecimal effectiveBundlePrice(BigDecimal price, LocalDateTime startsAt, LocalDateTime endsAt, LocalDateTime nowUtc) {
        return startsAt != null && endsAt != null && !nowUtc.isBefore(startsAt) && nowUtc.isBefore(endsAt)
                ? BigDecimal.ZERO : price;
    }

    private Bundle active(long id) {
        // app-stats persists LocalDateTime through Hibernate configured with UTC. JDBC reads the stored UTC wall time,
        // so compare it with UTC here, then let the API continue presenting the configured Vietnam local time.
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        List<Bundle> bs = jdbc.query("""
                SELECT b.id,b.name,b.image_id,b.image_url,b.bundle_price,b.sales_limit,
                       b.free_starts_at,b.free_ends_at
                  FROM product_bundles b
                 WHERE b.id=? AND b.del_flag=false AND b.status='ACTIVE'
                   AND (b.starts_at IS NULL OR b.starts_at<=timezone('Asia/Ho_Chi_Minh',now()))
                   AND (b.ends_at IS NULL OR b.ends_at>timezone('Asia/Ho_Chi_Minh',now()))
                   AND (
                       NOT EXISTS (SELECT 1 FROM merchandising_schedules ms
                                    WHERE ms.product_bundle_id=b.id)
                       OR EXISTS (
                           SELECT 1 FROM merchandising_schedules ms
                            WHERE ms.product_bundle_id=b.id AND ms.status='PUBLISHED'
                              AND ms.starts_at<=timezone('Asia/Ho_Chi_Minh',now())
                              AND ms.ends_at>timezone('Asia/Ho_Chi_Minh',now())
                              AND ((ms.weekdays IS NOT NULL AND ms.weekdays<>'' AND
                                    (','||ms.weekdays||',') LIKE '%,'||extract(isodow FROM timezone('Asia/Ho_Chi_Minh',now()))::int||',%')
                                   OR ((ms.weekdays IS NULL OR ms.weekdays='') AND
                                       (ms.slot<>'WEEKEND' OR extract(isodow FROM timezone('Asia/Ho_Chi_Minh',now())) IN (6,7))))
                              AND (ms.months IS NULL OR ms.months='' OR
                                   (','||ms.months||',') LIKE '%,'||extract(month FROM timezone('Asia/Ho_Chi_Minh',now()))::int||',%')
                              AND (ms.slot='WEEKEND'
                                   OR (ms.slot='MORNING' AND (timezone('Asia/Ho_Chi_Minh',now()))::time>=TIME '05:00'
                                       AND (timezone('Asia/Ho_Chi_Minh',now()))::time<TIME '12:00')
                                   OR (ms.slot='AFTERNOON' AND (timezone('Asia/Ho_Chi_Minh',now()))::time>=TIME '12:00'
                                       AND (timezone('Asia/Ho_Chi_Minh',now()))::time<TIME '18:00'))
                       )
                   )
                """,
                (rs,n)-> {
                    Long imageId = rs.getObject(3, Long.class);
                    String imageUrl = imageId != null ? "/api/public/images/" + imageId : rs.getString(4);
                    BigDecimal price = effectiveBundlePrice(rs.getBigDecimal(5),
                            rs.getObject(7, LocalDateTime.class), rs.getObject(8, LocalDateTime.class), nowUtc);
                    return new Bundle(rs.getLong(1),rs.getString(2),imageUrl,price,rs.getObject(6,Integer.class),List.of());
                },id);
        if(bs.isEmpty()) throw new BadRequestException("Combo đã ngừng bán hoặc hết hạn");
        Bundle b=bs.get(0);
        List<Component> parts=jdbc.query("SELECT bi.id,bi.coffee_id,c.name,bi.quantity,bi.optional,bi.choice_group,c.price,(c.status='AVAILABLE' AND c.auto_sold_out=false),cat.product_type FROM product_bundle_items bi JOIN coffees c ON c.id=bi.coffee_id JOIN categories cat ON cat.id=c.category_id WHERE bi.bundle_id=? AND bi.del_flag=false AND c.del_flag=false AND c.status='AVAILABLE' AND c.auto_sold_out=false AND cat.del_flag=false AND cat.product_type='DRINK' AND bi.optional=false AND EXISTS (SELECT 1 FROM recipes r WHERE r.coffee_id=c.id AND r.is_active=true AND r.del_flag=false) ORDER BY bi.display_order,bi.id",
                (rs,n)->new Component(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getInt(4),rs.getBoolean(5),rs.getString(6),rs.getBigDecimal(7),rs.getBoolean(8),rs.getString(9)),id);
        Long all=jdbc.queryForObject("SELECT count(*) FROM product_bundle_items WHERE bundle_id=? AND del_flag=false",Long.class,id);
        if(all==null || all<MIN_BUNDLE_COMPONENTS || all>MAX_BUNDLE_COMPONENTS || parts.size()!=all.intValue()
                || parts.stream().anyMatch(Component::optional)
                || parts.stream().map(Component::coffeeId).distinct().count()!=parts.size())
            throw new BadRequestException("Combo cần từ 2 đến 5 loại đồ uống khác nhau, bắt buộc và đang bán, còn hàng");
        BigDecimal standalone=parts.stream()
                .map(p->p.price().multiply(BigDecimal.valueOf(p.quantity())))
                .reduce(BigDecimal.ZERO,BigDecimal::add);
        if(b.basePrice()==null || b.basePrice().signum()<0 || b.basePrice().compareTo(standalone)>0)
            throw new BadRequestException("Giá combo không còn phù hợp với tổng giá lẻ các thành phần; vui lòng cập nhật combo");
        if (b.salesLimit() != null) {
            Integer sold = jdbc.queryForObject("SELECT COALESCE(SUM(s.quantity),0)::int FROM order_bundle_sales s JOIN orders o ON o.id=s.order_id WHERE s.bundle_id=? AND o.del_flag=false AND o.status NOT IN ('CANCELLED','REJECTED')", Integer.class, id);
            if (sold != null && sold >= b.salesLimit()) throw new BadRequestException("Combo đã đạt giới hạn số lượng bán");
        }
        return new Bundle(b.id(),b.name(),b.imageUrl(),b.basePrice(),b.salesLimit(),parts);
    }
    private static String encode(List<Long> ids) { return String.join(",", ids.stream().map(String::valueOf).toList()); }
    private static List<Long> decode(String s) { return s==null || s.isBlank()?List.of():Arrays.stream(s.split(",")).map(Long::valueOf).toList(); }
    public Purchase resolve(long bundleId, int qty, List<Long> optionalIds) {
        if(qty<1 || qty>99) throw new BadRequestException("Số lượng combo không hợp lệ");
        if (optionalIds != null && !optionalIds.isEmpty()) {
            throw new BadRequestException("Combo cà phê không hỗ trợ món tùy chọn");
        }
        Bundle b=active(bundleId); List<Long> chosen=List.of();
        List<PricingService.InputLine> lines=new ArrayList<>();
        List<IncludedUnit> includedUnits=new ArrayList<>();
        for(Component p:b.components()) {
            if(!p.available()) throw new BadRequestException(p.name()+" trong combo đã hết hàng");
            Coffee coffee=coffeeService.get(p.coffeeId());
            String note="Combo: "+b.name()+(p.choiceGroup()==null||p.choiceGroup().isBlank()?"":" · "+p.choiceGroup());
            for(int n=0;n<p.quantity()*qty;n++) {
                includedUnits.add(new IncludedUnit(coffee,note,p.price()));
            }
        }

        // Allocate the fixed combo price over its included component units. This keeps invoice/order lines
        // readable and makes component revenue analytics reflect the actual bundle revenue distribution.
        BigDecimal bundleTotal=b.basePrice().multiply(BigDecimal.valueOf(qty));
        BigDecimal totalWeight=includedUnits.stream().map(IncludedUnit::weight).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal allocated=BigDecimal.ZERO;
        for (int i=0;i<includedUnits.size();i++) {
            IncludedUnit unit=includedUnits.get(i);
            BigDecimal price=i==includedUnits.size()-1
                    ? bundleTotal.subtract(allocated)
                    : bundleTotal.multiply(unit.weight()).divide(totalWeight,2,java.math.RoundingMode.DOWN);
            lines.add(new PricingService.InputLine(unit.coffee(),1,unit.note(),price));
            allocated=allocated.add(price);
        }
        return new Purchase(b,qty,List.copyOf(chosen),BigDecimal.ZERO,b.basePrice(),lines);
    }
    @Transactional public void add(Cart cart,long bundleId,int quantity,List<Long> options) {
        resolve(bundleId,quantity,options);
        jdbc.update("INSERT INTO cart_bundle_lines(cart_id,bundle_id,quantity,optional_item_ids) VALUES(?,?,?,?)",cart.getId(),bundleId,quantity,encode(options==null?List.of():options));
    }
    /** Changes how many of a combo line are in the cart; the combo is resolved again so sold-out parts are caught. */
    @Transactional public void updateQuantity(Cart cart,long lineId,int quantity) {
        if(quantity<1 || quantity>99) throw new BadRequestException("Số lượng combo phải từ 1 đến 99");
        var line=jdbc.query("SELECT bundle_id,optional_item_ids FROM cart_bundle_lines WHERE id=? AND cart_id=?",
                (rs,n)->new Object[]{rs.getLong(1),rs.getString(2)},lineId,cart.getId());
        if(line.isEmpty()) throw new BadRequestException("Không tìm thấy combo trong giỏ");
        resolve((Long)line.get(0)[0],quantity,decode((String)line.get(0)[1]));
        jdbc.update("UPDATE cart_bundle_lines SET quantity=? WHERE id=? AND cart_id=?",quantity,lineId,cart.getId());
    }
    @Transactional public void remove(Cart cart,long lineId) {
        if(jdbc.update("DELETE FROM cart_bundle_lines WHERE id=? AND cart_id=?",lineId,cart.getId())==0) throw new BadRequestException("Không tìm thấy combo trong giỏ");
    }
    public List<CartBundle> display(Cart cart) {
        return jdbc.query("SELECT id,bundle_id,quantity,optional_item_ids FROM cart_bundle_lines WHERE cart_id=? ORDER BY id",(rs,n)->{
            long id=rs.getLong(1),bundleId=rs.getLong(2); int qty=rs.getInt(3);List<Long> opts=decode(rs.getString(4));
            Purchase p=resolve(bundleId,qty,opts);
            List<CartComponent> selectedComponents=p.bundle().components().stream()
                    .filter(c -> !c.optional() || p.selected().contains(c.itemId()))
                    .map(c -> new CartComponent(c.coffeeId(),c.name(),c.quantity(),c.optional(),c.choiceGroup(),c.price()))
                    .toList();
            return new CartBundle(id,bundleId,p.bundle().name(),p.bundle().imageUrl(),qty,p.selected(),selectedComponents,
                    p.unitPrice(),p.unitPrice().multiply(BigDecimal.valueOf(qty)));
        },cart.getId());
    }
    public List<Purchase> purchases(Cart cart) {
        return jdbc.query("SELECT bundle_id,quantity,optional_item_ids FROM cart_bundle_lines WHERE cart_id=? ORDER BY id",(rs,n)->resolve(rs.getLong(1),rs.getInt(2),decode(rs.getString(3))),cart.getId());
    }
    public List<PricingService.InputLine> lines(Cart cart) {
        return purchases(cart).stream().flatMap(p->p.lines().stream()).toList();
    }
    public void saveSales(long orderId,List<Purchase> purchases) {
        for(Purchase p:purchases) {
            // Serialize checkout attempts per bundle so two customers cannot exceed the configured cap.
            List<Integer[]> configuredLimits = jdbc.query("SELECT sales_limit,per_customer_limit FROM product_bundles WHERE id=? AND del_flag=false FOR UPDATE",
                    (rs,n)->new Integer[]{(Integer)rs.getObject(1),(Integer)rs.getObject(2)}, p.bundle().id());
            if (configuredLimits.isEmpty()) throw new BadRequestException("Combo không còn tồn tại");
            Integer salesLimit = configuredLimits.get(0)[0];
            Integer perCustomerLimit = configuredLimits.get(0)[1];
            if (salesLimit != null) {
                Integer sold = jdbc.queryForObject("SELECT COALESCE(SUM(s.quantity),0)::int FROM order_bundle_sales s JOIN orders o ON o.id=s.order_id WHERE s.bundle_id=? AND o.del_flag=false AND o.status NOT IN ('CANCELLED','REJECTED')", Integer.class, p.bundle().id());
                if (sold != null && sold + p.quantity() > salesLimit) {
                    throw new BadRequestException("Số combo còn lại không đủ (còn " + Math.max(0, salesLimit - sold) + ")");
                }
            }
            if (perCustomerLimit != null) {
                Long customerId = jdbc.queryForObject("SELECT customer_id FROM orders WHERE id=? AND del_flag=false", Long.class, orderId);
                if (customerId == null) throw new BadRequestException("Combo này giới hạn theo khách hàng; hãy đăng nhập hoặc nhập số điện thoại để xác định khách");
                Integer customerSold = jdbc.queryForObject("SELECT COALESCE(SUM(s.quantity),0)::int FROM order_bundle_sales s JOIN orders o ON o.id=s.order_id WHERE s.bundle_id=? AND o.customer_id=? AND o.del_flag=false AND o.status NOT IN ('CANCELLED','REJECTED')", Integer.class, p.bundle().id(), customerId);
                if (customerSold != null && customerSold + p.quantity() > perCustomerLimit) {
                    throw new BadRequestException("Bạn đã đạt giới hạn " + perCustomerLimit + " combo cho khách hàng này");
                }
            }
            String snapshot=p.lines().stream().map(l->l.coffee().getId()+"x"+l.quantity()).reduce((a,b)->a+","+b).orElse("");
            org.springframework.jdbc.support.GeneratedKeyHolder holder=new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(connection -> {
                var ps=connection.prepareStatement("INSERT INTO order_bundle_sales(order_id,bundle_id,bundle_name,quantity,unit_price,optional_total,component_snapshot) VALUES(?,?,?,?,?,?,?)",new String[]{"id"});
                ps.setLong(1,orderId); ps.setLong(2,p.bundle().id()); ps.setString(3,p.bundle().name());
                ps.setInt(4,p.quantity()); ps.setBigDecimal(5,p.bundle().basePrice());
                ps.setBigDecimal(6,p.optionalUnitPrice().multiply(BigDecimal.valueOf(p.quantity())));
                ps.setString(7,snapshot); return ps;
            },holder);
            long saleId=java.util.Objects.requireNonNull(holder.getKey()).longValue();
            for(var line:p.lines()) jdbc.update("INSERT INTO order_bundle_components(sale_id,coffee_id,quantity,line_total) VALUES(?,?,?,?)",
                    saleId,line.coffee().getId(),line.quantity(),line.fixedPrice().multiply(BigDecimal.valueOf(line.quantity())));
        }
    }
    private record IncludedUnit(Coffee coffee,String note,BigDecimal weight) {}
}
