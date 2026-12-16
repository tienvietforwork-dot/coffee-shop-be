# app-stats -- Thong ke va dieu chinh san pham (Product Stats)

## Gioi thieu

`app-stats` la mot module admin-tool doc lap trong he thong coffee-shop-be. App nay
**khong co dang nhap / bang users cua rieng no** -- no tin tuong hoan toan vao JWT
da duoc phat hanh boi `app-core` (module chinh, so huu Auth/Users). Vi vay:

- Bien moi truong `JWT_SECRET` cua app nay **phai giong het** `JWT_SECRET` cua
  `app-core`, vi ca hai deu dung chung mot secret key de ky/verify token (HMAC-SHA).
- App nay chi **verify** token (khong co `generateToken`), khong tra cuu database
  nguoi dung -- toan bo thong tin (username, role) duoc lay truc tiep tu claims
  cua JWT.
- Tat ca cac endpoint (tru `/actuator/health`) yeu cau role `ADMIN`. Day la quyet
  dinh cua team: ca 3 module ve tinh (`app-crm`, `app-stats`, `app-promotions`)
  deu la cong cu quan tri noi bo, chi danh cho ADMIN, khong can phan quyen phuc
  tap nhieu role nhu app-core.
- Database: dung chung mot Neon Postgres voi `app-core`, nhung moi module tu
  quan ly bang cua minh. `ddl-auto: none` -- schema duoc tao thu cong qua DBeaver,
  khong dung Hibernate auto-generate hay migration tool nao.

### Cap nhat Product Placement theo danh muc

Truoc khi chay ban BE co truong `target_category_id`, hay chay thu cong file
`database/migrations/20261112_product_placement_target_category.sql` tren database
dung chung bang DBeaver. Hibernate dang de `ddl-auto: none`, nen ung dung khong tu
tao cot hoac index nay.

### Cap nhat Product Bundle (combo)

Truoc khi deploy ban co anh combo va nhom lua chon cho khach, chay thu cong file
`database/migrations/20261112_product_bundle_images_choices.sql` tren database
dung chung bang DBeaver. File nay them `image_id`, `image_url` vao
`product_bundles` va `choice_group` vao `product_bundle_items`; can chay mot lan
truoc khi cap nhat ca `app-stats` va `app-core`.

### Lich su trưng bay, combo va recommendation

Truoc khi deploy cac thay doi lich su, tu dong tam dung combo co mon da ngung kinh doanh,
va quy ket don recommendation, chay thu cong file
`app-stats/sql/20261210_merchandising_recommendation_use_cases.sql` tren database dung chung.
Can chay file nay truoc khi cap nhat `app-core` va `app-stats`; Hibernate khong tu tao cot/bang.

Truoc khi cap nhat cac UC merchandising/combo/recommendation con lai (gioi han so combo,
loai tru placement, A/B test, tracking placement va gia von nguyen lieu), chay thu cong
`app-stats/sql/20261212_merchandising_uc_completion.sql` tren database dung chung.
Sau do nhap gia von cho tung don vi nguyen lieu tai trang Nguyen lieu; loi nhuan combo
chi hien khi cong thuc co du gia von. Snapshot chi ap dung cho cac don moi sau khi du lieu
gia von duoc khai bao.

Truoc khi deploy cac truong kiem soat trưng bay, gioi han combo theo khach va giai phap
recommendation (gioi han tan suat, loai tru san pham va gan visitor voi don), chay thu cong
`app-stats/sql/20261213_merchandising_recommendation_controls.sql` tren database dung chung.
Chay file nay sau `20261210_merchandising_recommendation_use_cases.sql` va
`20261212_merchandising_uc_completion.sql`, truoc khi cap nhat `app-core` va `app-stats`.
Hibernate dang de `ddl-auto: none` nen schema se khong tu cap nhat.

### Phan loai danh muc cho Cross-sell

Truoc khi cap nhat code Cross-sell, chay thu cong file
`database/migrations/20261112_cross_sell_product_types.sql` tren database dung
chung. Danh muc cu mac dinh la `DRINK`; vao Thuc don → Danh muc san pham de doi
danh muc banh/do an thanh `FOOD`, va cac mon them thanh `ADD_ON`. Cross-sell chi
cho phep va hien thi cac san pham thuoc hai loai nay.

## Chay local

1. Copy file env mau:
   ```bash
   cp .env.example .env
   ```
2. Mo `.env` va dien:
   - `JWT_SECRET` -- copy chinh xac tu `.env` cua `app-core`.
   - `SPRING_DATASOURCE_URL` / `USERNAME` / `PASSWORD` -- connection string Neon
     (co the dung chung connection string voi `app-core`).
3. Chay app:
   ```bash
   ./mvnw spring-boot:run
   ```
   Tren Windows:
   ```bash
   mvnw.cmd spring-boot:run
   ```

## Vi du test bang curl

Buoc 1 -- lay token tu app-core (dang nhap voi tai khoan co role ADMIN):

```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username": "admin", "password": "your-password"}'
```

Buoc 2 -- goi thu endpoint ping cua app-stats bang token vua lay duoc:

```bash
curl http://localhost:8082/api/ping \
  -H "Authorization: Bearer <access_token_tu_buoc_1>"
```

Response mau:

```json
{
  "module": "app-stats",
  "authenticatedAs": "admin",
  "authorities": ["ROLE_ADMIN"]
}
```

## Can lam tiep (what to build next)

1. Thiet ke bang du lieu can cho thong ke/dieu chinh san pham (vi du: bang
   `product_stat_notes` luu ghi chu phan tich, canh bao ton kho theo san pham,
   de xuat dieu chinh gia/so luong...). Tao bang nay **thu cong** tren Neon qua
   DBeaver, theo dung quy trinh trong `SETUP_GUIDE.docx` cua team (khong dung
   Hibernate ddl-auto, khong dung migration tool).
2. Viet `@Entity` tuong ung (vi du `ProductStatNote.java`) trong package
   `com.coffeeshop.stats.entity`, anh xa dung ten cot da tao tren Neon.
3. Viet `Repository` (Spring Data JPA), `Service`, `Controller` theo dung pattern
   da co san trong `app-core` (xem `app-core/src/main/java/com/coffeeshop/...`
   de tham khao cach to chuc code, DTO request/response, exception handling...).
4. Xoa `PingController` (chi la placeholder de xac nhan JWT hoat dong dung) khi
   da co controller thuc te.
5. Deploy len Render nhu mot Web Service rieng, voi Root Directory = `app-stats`.
