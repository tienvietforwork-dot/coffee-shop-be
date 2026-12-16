package com.coffeeshop.stats.service;

import com.coffeeshop.stats.entity.*;
import com.coffeeshop.stats.dto.response.ProductPlacementResponse;
import com.coffeeshop.stats.entity.enums.CoffeeStatus;
import com.coffeeshop.stats.entity.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor
public class MerchandisingScheduleService {
    private final MerchandisingScheduleRepository schedules;
    private final CoffeeRepository coffees;
    private final com.coffeeshop.stats.repository.ProductBundleRepository bundles;
    private final ProductPlacementService placements;
    private final MerchandisingChangeHistoryService history;
    private static final ZoneId SHOP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> SECTIONS = Set.of("HOME","FEATURED","BEST_SELLER","NEW_ARRIVAL","RECOMMENDED");
    private static final Set<String> SLOTS = Set.of("MORNING","AFTERNOON","WEEKEND");
    public record Input(String name,Long coffeeId,Long productBundleId,String section,String slot,Integer priority,LocalDateTime startsAt,LocalDateTime endsAt,List<Integer> weekdays,List<Integer> months) {}
    private ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private MerchandisingSchedule require(long id){return schedules.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Không tìm thấy lịch"));}
    private static Set<Integer> decode(String value){Set<Integer> result=new TreeSet<>();if(value!=null&&!value.isBlank())for(String s:value.split(","))result.add(Integer.parseInt(s));return result;}
    private static String encode(Collection<Integer> values){return values==null||values.isEmpty()?null:String.join(",",new TreeSet<>(values).stream().map(String::valueOf).toList());}
    private Set<Integer> weekdays(MerchandisingSchedule x){Set<Integer> explicit=decode(x.getWeekdays());if(!explicit.isEmpty())return explicit;return "WEEKEND".equals(x.getSlot())?Set.of(6,7):Set.of(1,2,3,4,5,6,7);}
    private Set<Integer> months(MerchandisingSchedule x){Set<Integer> m=decode(x.getMonths());return m.isEmpty()?Set.of(1,2,3,4,5,6,7,8,9,10,11,12):m;}
    private boolean matches(MerchandisingSchedule x,LocalDateTime at){
        if(!"PUBLISHED".equals(x.getStatus())||at.isBefore(x.getStartsAt())||!at.isBefore(x.getEndsAt()))return false;
        if(!weekdays(x).contains(at.getDayOfWeek().getValue())||!months(x).contains(at.getMonthValue()))return false;
        LocalTime time=at.toLocalTime();
        if("MORNING".equals(x.getSlot()))return !time.isBefore(LocalTime.of(5,0))&&time.isBefore(LocalTime.NOON);
        if("AFTERNOON".equals(x.getSlot()))return !time.isBefore(LocalTime.NOON)&&time.isBefore(LocalTime.of(18,0));
        return true;
    }
    private void validate(Input x){
        if(x==null||(x.coffeeId()==null)==(x.productBundleId()==null)||x.name()==null||x.name().isBlank()||x.name().length()>150)throw bad("Tên lịch và đúng một đối tượng cà phê/combo là bắt buộc, tên tối đa 150 ký tự");
        if(x.section()==null||!SECTIONS.contains(x.section()))throw bad("Khu vực trưng bày không hợp lệ");
        if(x.slot()==null||!SLOTS.contains(x.slot()))throw bad("Khung lịch chỉ hỗ trợ buổi sáng, buổi chiều hoặc cuối tuần");
        if(x.startsAt()==null||x.endsAt()==null||!x.startsAt().isBefore(x.endsAt()))throw bad("Ngày bắt đầu phải nhỏ hơn ngày kết thúc");
        if(x.priority()!=null&&(x.priority()<0||x.priority()>10000))throw bad("Ưu tiên từ 0 đến 10000");
        if(x.weekdays()!=null&&x.weekdays().stream().anyMatch(v->v==null||v<1||v>7))throw bad("Ngày trong tuần phải từ 1 đến 7");
        if(x.months()!=null&&x.months().stream().anyMatch(v->v==null||v<1||v>12))throw bad("Tháng phải từ 1 đến 12");
        if("WEEKEND".equals(x.slot())&&x.weekdays()!=null&&!x.weekdays().isEmpty()&&!Set.of(6,7).containsAll(x.weekdays()))throw bad("Lịch cuối tuần chỉ cho phép thứ Bảy và Chủ Nhật");
    }

    private void apply(MerchandisingSchedule r, Input x) {
        validate(x);
        r.setName(x.name().trim());
        if (x.coffeeId() != null) {
            r.setCoffee(coffees.findById(x.coffeeId()).orElseThrow(() -> bad("Sản phẩm không tồn tại")));
            r.setProductBundle(null);
        } else {
            r.setCoffee(null);
            r.setProductBundle(bundles.findById(x.productBundleId())
                    .orElseThrow(() -> bad("Combo không tồn tại")));
        }
        r.setSection(x.section());
        r.setSlot(x.slot());
        r.setPriority(x.priority() == null ? 0 : x.priority());
        r.setStartsAt(x.startsAt());
        r.setEndsAt(x.endsAt());
        r.setWeekdays(encode(x.weekdays()));
        r.setMonths(encode(x.months()));
        r.setUpdatedAt(now());
    }

    private boolean intersects(Set<Integer> x,Set<Integer> y){return !Collections.disjoint(x,y);}
    private void checkConflict(MerchandisingSchedule r){
        for(MerchandisingSchedule other:schedules.findAll()){
            if(Objects.equals(other.getId(),r.getId())||!"PUBLISHED".equals(other.getStatus()))continue;
            boolean sameTarget = r.getProductBundle() != null
                    ? other.getProductBundle() != null && other.getProductBundle().getId().equals(r.getProductBundle().getId())
                    : other.getProductBundle() == null && other.getCoffee() != null && r.getCoffee() != null
                    && other.getCoffee().getId().equals(r.getCoffee().getId());
            if(!sameTarget||!other.getSection().equals(r.getSection()))continue;
            if(!other.getStartsAt().isBefore(r.getEndsAt())||!r.getStartsAt().isBefore(other.getEndsAt()))continue;
            if(!intersects(weekdays(other),weekdays(r))||!intersects(months(other),months(r)))continue;
            if(("MORNING".equals(r.getSlot())&&"AFTERNOON".equals(other.getSlot()))||("AFTERNOON".equals(r.getSlot())&&"MORNING".equals(other.getSlot())))continue;
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Lịch chồng với lịch #"+other.getId()+" (cùng sản phẩm và khu vực)");
        }
    }
    private Map<String,Object> output(MerchandisingSchedule r,LocalDateTime now){
        Map<String,Object> m=new LinkedHashMap<>();
        m.put("id",r.getId());m.put("name",r.getName());
        if (r.getProductBundle() != null) {
            m.put("targetType", "BUNDLE");m.put("productBundleId",r.getProductBundle().getId());
            m.put("targetName",r.getProductBundle().getName());m.put("coffeeName",r.getProductBundle().getName());
            m.put("price",r.getProductBundle().getBundlePrice());m.put("imageUrl",r.getProductBundle().imageSrc());
        } else if (r.getCoffee() != null) {
            m.put("targetType", "COFFEE");m.put("coffeeId",r.getCoffee().getId());
            m.put("targetName",r.getCoffee().getName());m.put("coffeeName",r.getCoffee().getName());
            m.put("price",r.getCoffee().getPrice());m.put("imageUrl",r.getCoffee().imageSrc());
        }
        m.put("section",r.getSection());m.put("slot",r.getSlot());m.put("priority",r.getPriority());
        m.put("startsAt",r.getStartsAt());m.put("endsAt",r.getEndsAt());m.put("weekdays",decode(r.getWeekdays()));
        m.put("months",decode(r.getMonths()));m.put("status",r.getStatus());m.put("visibleNow",matches(r,now));return m;
    }
    private LocalDateTime now(){return LocalDateTime.now(SHOP_ZONE);}
    @Transactional(readOnly=true) public List<Map<String,Object>> list(){LocalDateTime t=now();return schedules.findAllByOrderByPriorityDescIdDesc().stream().map(r->output(r,t)).toList();}
    @Transactional public Map<String,Object> create(Input x){MerchandisingSchedule r=new MerchandisingSchedule();apply(r,x);r=schedules.saveAndFlush(r);history.record("SCHEDULE",r.getId(),"CREATE",null,snapshot(r),"Tạo lịch trưng bày");return output(r,now());}
    @Transactional public Map<String,Object> update(long id,Input x){MerchandisingSchedule r=require(id);if("PUBLISHED".equals(r.getStatus()))throw bad("Thu hồi lịch trước khi chỉnh sửa");Map<String,Object> before=snapshot(r);apply(r,x);r=schedules.saveAndFlush(r);history.record("SCHEDULE",r.getId(),"UPDATE",before,snapshot(r),"Sửa lịch trưng bày");return output(r,now());}
    @Transactional public Map<String,Object> publish(long id){MerchandisingSchedule r=require(id);if(!SLOTS.contains(r.getSlot()))throw bad("Khung lịch cũ không còn hỗ trợ; hãy sửa lịch và chọn buổi sáng, buổi chiều hoặc cuối tuần");if(!r.getEndsAt().isAfter(now()))throw bad("Không thể công bố lịch hết hạn");if(r.getCoffee()!=null&&(r.getCoffee().getStatus()!=CoffeeStatus.AVAILABLE||r.getCoffee().isAutoSoldOut()))throw bad("Sản phẩm không sẵn bán");checkConflict(r);Map<String,Object> before=snapshot(r);r.setStatus("PUBLISHED");r=schedules.saveAndFlush(r);history.record("SCHEDULE",r.getId(),"PUBLISH",before,snapshot(r),"Công bố lịch trưng bày");return output(r,now());}
    @Transactional public Map<String,Object> unpublish(long id){MerchandisingSchedule r=require(id);Map<String,Object> before=snapshot(r);r.setStatus("DRAFT");r=schedules.saveAndFlush(r);history.record("SCHEDULE",r.getId(),"UNPUBLISH",before,snapshot(r),"Thu hồi lịch trưng bày");return output(r,now());}
    @Transactional public void delete(long id){MerchandisingSchedule r=require(id);if("PUBLISHED".equals(r.getStatus()))throw bad("Thu hồi lịch trước khi xóa");history.record("SCHEDULE",r.getId(),"DELETE",snapshot(r),null,"Xóa lịch trưng bày");schedules.delete(r);}
    @Transactional(readOnly=true) public List<Map<String,Object>> preview(long id){MerchandisingSchedule r=require(id);return List.of(output(r,now()));}
    @Transactional(readOnly=true)
    public List<Map<String,Object>> publicNow(){
        LocalDateTime t=now();
        Set<String> seen=new HashSet<>();
        Map<Long,Integer> appearances=new HashMap<>();
        Map<Long,Integer> caps=new HashMap<>();
        for(ProductPlacementResponse placement:placements.findPublicRules(null)){
            Long coffeeId=placement.coffee().id();
            appearances.merge(coffeeId,1,Integer::sum);
            if(placement.appearanceLimit()!=null)caps.merge(coffeeId,placement.appearanceLimit(),Math::min);
        }
        List<Map<String,Object>> result=new ArrayList<>();
        for(MerchandisingSchedule r:schedules.findAllByOrderByPriorityDescIdDesc()){
            Coffee coffee=r.getCoffee();
            if(coffee==null||!matches(r,t)||coffee.getStatus()!=CoffeeStatus.AVAILABLE||coffee.isAutoSoldOut())continue;
            String key=r.getSection()+":"+coffee.getId();
            int count=appearances.getOrDefault(coffee.getId(),0);
            Integer limit=caps.get(coffee.getId());
            if((limit!=null&&count>=limit)||!seen.add(key))continue;
            appearances.put(coffee.getId(),count+1);
            result.add(output(r,t));
        }
        return result;
    }
    @Transactional(readOnly=true) public boolean hasBundleSchedule(Long bundleId){return schedules.existsByProductBundle_Id(bundleId);}
    @Transactional(readOnly=true) public boolean hasPublishedBundleSchedule(Long bundleId){return schedules.existsByProductBundle_IdAndStatus(bundleId,"PUBLISHED");}
    @Transactional(readOnly=true) public boolean isBundleScheduledNow(Long bundleId,LocalDateTime at){return schedules.findAllByProductBundle_Id(bundleId).stream().anyMatch(schedule->matches(schedule,at));}

    private Map<String,Object> snapshot(MerchandisingSchedule schedule){
        Map<String,Object> state=new LinkedHashMap<>();
        state.put("name",schedule.getName());
        state.put("targetType",schedule.getProductBundle()==null?"COFFEE":"BUNDLE");
        state.put("targetId",schedule.getProductBundle()==null
                ?(schedule.getCoffee()==null?null:schedule.getCoffee().getId()):schedule.getProductBundle().getId());
        state.put("targetName",schedule.getProductBundle()==null
                ?(schedule.getCoffee()==null?null:schedule.getCoffee().getName()):schedule.getProductBundle().getName());
        state.put("section",schedule.getSection());state.put("slot",schedule.getSlot());state.put("priority",schedule.getPriority());
        state.put("startsAt",schedule.getStartsAt());state.put("endsAt",schedule.getEndsAt());
        state.put("weekdays",decode(schedule.getWeekdays()));state.put("months",decode(schedule.getMonths()));state.put("status",schedule.getStatus());
        return state;
    }
}
