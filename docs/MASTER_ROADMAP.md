# MEDIARY — Ece ve İdil Tam Proje Yol Haritası (v2.0)

**BIL372 Veritabanı Sistemleri · 21 Kasım–3 Aralık 2026 · Son teslim 3 Aralık 23:59**

> **Bu dosya hem geliştirme rehberi hem kabul kriteri belgesidir.** Görevleri `PROJECT_TRACKER.md` üzerinden işaretleyin; her tamamlanan işin commit/PR linkini, testini ve rapor kanıtını saklayın. Önceki belgelerdeki “Custom Lists = Ece” ataması **geçersizdir**; **Custom Lists = İdil**.

## 1. Nereden başlıyoruz, hedefimiz ne?

**Şu ana kadar doğrulanan:** Java 17 + Maven kurulumu, çalışan Spring Boot sunucusu, MySQL 8 `mediary_db`, 8 tablo ve 8 FK, 3 demo medya kaydı, `GET /api/media` ve başlığa göre arama, private GitHub repository ve ilk push, Ece feature branch. **Henüz doğrulanmayan:** İdil'in clone/kurulumu; auth, review, library, lists, admin, 250K veri, indeks analizi, DB roller, final raporu.

**Ürün:** Kullanıcıların film/dizi/kitap takip etmesi, izleme/okuma durumu, 1–10 puan ve yorum, kişisel listeler; admin katalog CRUD. **Kapsam dışı:** canlı dış API senkronizasyonu, mesajlaşma/push, medya streaming.

**Mimari:** HTML + Bootstrap + JavaScript/Thymeleaf → Java 17 / Spring Boot Controller–Service–Repository (Spring JDBC) → MySQL 8; aynı kök projede iki ayrı geliştirici modülü. Birden fazla tabloyu değiştiren işlemlerde transaction.

## 2. KESİN görev dağılımı

| Ece — Kullanıcı ve Review | İdil — Katalog ve Listeler |
|---|---|
| Kayıt, giriş, çıkış, session, rol kontrolü, şifre hash | Medya keşfet/arama/filtre/sıralama ve katalog UI |
| Review CRUD, public review endpoint'i, sahiplik kontrolü | Film/dizi/kitap detay ekranları; review endpoint'ini tüketir |
| Personal Library ve durum filtreleri, UI | Admin medya ekleme/güncelleme/silme ve yetki testi |
| Review ortalama/oy sayısı transaction, rollback | **Custom Lists + List Items CRUD, frontend, owner/duplicate testleri** |
| Kullanıcı + ≥250.000 review bulk data üretimi | Medya + list seed/bulk data üretimi; medya transaction |
| **3** karmaşık sorgu + **1** view + indeks planları | **2** karmaşık sorgu + **1** view + indeks planları |

**Eşit katkı:** İkiniz de SQL, backend, UI, test, EXPLAIN, dokümantasyon ve final sunumuna katkı veriyorsunuz. 3 vs 2 analitik sorgu sayısı tek başına iş yükü ölçüsü değildir: İdil ekstra liste modülünü üstlenir; performans testlerini dengeli paylaştırın.

## 3. Ortak çalışma kuralları — ilk gün onayla

- [ ] Ana repo `ekarakas48/Mediary` (private); `main` kararlı; Ece `feature/ece-interactions`, İdil `feature/idil-catalog`. Her modül testle birlikte PR ile birleştirilir.
- [ ] Herkes kendi yerel MySQL hesabı ve `.env` dosyasını kullanır. `.env` gitignore içinde; `.env.example` gerçek şifre içermez.
- [ ] Mevcut SQL tablo yapısı kaynak: `database/01_schema.sql`. Değişiklik gerekiyorsa numaralı migration, iki kişiye haber, PR. `DROP DATABASE` gibi veri kaybettiren işlemlerden kaçının.
- [ ] API şekilleri ve JSON anahtarları `docs/API_CONTRACT.md` **v2.0** içinde. `user_id` ve `role` istemci tarafından kanıt diye alınmaz; sunucu session'dan okur.
- [ ] Ortak kod (`pom.xml`, `application.properties`, SQL schema, auth entegrasyonu, ortak layout) değişikliği anlaşma gerektirir. Çakışma çıkarsa PR'de çözün.
- [ ] Kod tamamlandı = endpoint + UI + en az bir olumlu/olumsuz test + ekran/SQL/log kanıtı.

## 4. API sınırları ve bağımsız geliştirme

**Ece endpoints:** `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/logout`; `POST /api/reviews`, `PUT /api/reviews/{id}`, `DELETE /api/reviews/{id}`, `GET /api/library`, `GET /api/media/{id}/reviews`.

**İdil endpoints:** mevcut `GET /api/media` geliştirmeleri; `GET /api/media/{id}`; `POST/PUT/DELETE /api/admin/media[/{id}]`; **`GET/POST/PUT/DELETE /api/lists[/{id}]`, `GET/POST /api/lists/{id}/items`, `DELETE /api/lists/{id}/items/{media_id}`**.

**Tek bağımlılık:** İdil'in Admin ve Lists endpoint'leri kimlik/rol için Ece'nin session servisini kullanacak. **İdil bunun tamamlanmasını beklemeyecek:** kendi servis/SQL testlerini örnek bir test kullanıcısı ile yapacak, test-only authentication shim'i varsa sadece development profilinde ve finalde kapalı tutulacak. Detay ekranındaki yorumlar için Ece public-review endpoint hazır olana kadar mock JSON veya boş durum kullanacak.

## 5. Ece — geliştirilecek işler ve geçme kriterleri

### A. Authentication / session (22–23 Kasım)
- [ ] Register: username/email unique, BCrypt/uygun password hash, yeni hesap `Standard`, hassas veri sızmaması.
- [ ] Login: doğru/yanlış parola, session cookie (HttpOnly, SameSite; üretimde Secure), logout session invalidation, `GET /me`.
- [ ] Role/ownership: yetkisiz `401`, Standard admin'e `403`, başka kullanıcının review kaydına erişim engeli; browser write işlemleri için CSRF savunması.
- **Test kanıtı:** register başarılı; duplicate `409`; yanlış login `401`; logout sonrası `/me` `401`.

### B. Reviews + public reviews (23–26 Kasım)
- [ ] `review` tablosunda kullanıcı+medya tek etkileşim (UNIQUE). Status: `Finished`, `In_Progress`, `Plan_to_Watch`, `Plan_to_Read`; Book için Plan_to_Read, film/dizi için Plan_to_Watch.
- [ ] `rating` NULL olabilir; doluysa 1–10 integer; `review_text` opsiyonel. Yeni, değiştir, sil, sadece sahibi yönetebilir.
- [ ] `GET /api/media/{id}/reviews` için kamuya açık metinsel değerlendirmeler; plan kayıtları review listesine karışmasın.
- **Test:** yeni/tekrar kayıt, 1/10/geçersiz puan, NULL, farklı kullanıcı, list UI'nin beklediği JSON.

### C. Personal Library (24–25 Kasım)
- [ ] Giriş yapan kullanıcının medyaları `GET /api/library` ile listelenir; status filtreleri ve düzenleme/silme ekranı.
- **Test:** yalnızca kendi kayıtları ve doğru durumlar gelir.

### D. Review transaction (26–27 Kasım)
- [ ] Aynı transaction içinde review INSERT/UPDATE/DELETE ve `media.average_rating`, `total_vote_count` değerlerini güncelle.
- [ ] Formül: `COUNT(rating)` ve `COALESCE(AVG(rating),0)` yalnızca dolu rating; yeni puan +1, değiştirme aynı, kaldırma -1; count 0 → avg 0.
- [ ] `SELECT ... FOR UPDATE` veya eşdeğer kilitleme; rollback/failure ve eşzamanlı güncelleme kanıtı.
- [ ] Kullanıcı silinirse cascade review düşüşünün aggregate tutarlılığına etkisini ayrıca ele al.
- **Test:** 8, NULL, 10 ⇒ ortalama 9; update/delete; yapay hata ile ROLLBACK.

### E. Ölçek ve SQL kanıtları (27–30 Kasım)
- [ ] Gerçek olmayan sentetik 250K+ REVIEW satırı; yeterli sayıda kullanıcı/medya, UNIQUE ve FK korunur; bulk yükleme kullanılır.
- [ ] 3 analitik sorgu (ör. en aktif puanlayıcılar, kullanıcı tür tercihleri, yıllara göre top-rated), 1 view, indeks öncesi/sonrası EXPLAIN ve süre.

## 6. İdil — geliştirilecek işler ve geçme kriterleri

### A. Catalog & Search (22–24 Kasım)
- [ ] Mevcut `GET /api/media?q=` korunur; filtreler `media_type`, `genre`, `year_from`, `year_to`, `min_rating`, `sort`, `limit`; SQL parametreli, sort allowlist.
- [ ] Keşfet sayfasında arama/form/filtre/sıralama çalışır; hatalı parametreye 400; farklı filtre kombinasyonları test edilir.

### B. Media Detail (24–25 Kasım)
- [ ] `GET /api/media/{id}` MEDIA ile doğru subtype JOIN, Movie duration/director, TV season/episode, Book page/author/publisher.
- [ ] Detay sayfası ve Ece public reviews API tüketimi; API hazır değilken mock/boş mesaj.
- **Test:** 3 demo medya; bulunmayan ID `404`.

### C. Admin CRUD (25–26 Kasım)
- [ ] Yetki: sadece Admin katalog ekler/günceller/siler; Standard ve guest engellenir.
- [ ] `@Transactional` ile MEDIA ve tam bir doğru subtype INSERT; güncelleme/delete senaryoları; tür değiştirmeyi MVP'de engelle.
- [ ] Hatalı subtype/süre/sayfa sayısı için rollback; kaskat silme sonrası review/list_item davranışını test et.

### D. **Custom Lists — tamamen İdil** (26–27 Kasım)
- [ ] `GET/POST/PUT/DELETE /api/lists` ve `GET/POST/DELETE /api/lists/{id}/items` (API sözleşmesindeki 7 endpoint).
- [ ] Custom Lists UI: liste oluştur, açıklama/ad düzenle, listeye Movie+TV+Book ekle/çıkar, listeyi sil.
- [ ] Session'dan user ID; tüm işlemlerde liste sahipliği; list_item birleşik PK duplicate eklemeyi engeller (`409`).
- [ ] Liste silinince `list_item` ON DELETE CASCADE; başka kullanıcının listesine erişim yok.
- **Test:** çapraz hesap erişimi, duplicate media, başarısız FK, her medya türü.

### E. Ölçek ve SQL kanıtları (27–30 Kasım)
- [ ] Media katalog veri üretimi (çeşitli alt tipler), list/list_item örnekleri; batch script; benzersizlik/alt tip kontrolü.
- [ ] 2 analitik sorgu (ör. türlere göre popüler medya, listelerde en çok görülen içerikler), 1 view, indeks öncesi/sonrası EXPLAIN ve süre.

## 7. Veritabanında MUTLAKA çözülecek tasarım/uyarlama konuları

### 7.1 Disjoint + total specialization
Ara rapor `MEDIA` için **disjoint/total** vaat ediyor. Yalnızca FK tanımı bunu garanti etmez: `media_type='Movie'` olan kayıt `BOOK` alt tablosuna da yazılabilir veya alt satır hiç olmayabilir. Admin create/update işlemlerini transaction ile atomik yapın. Ayrı bir integrity audit sorgusu ile tür uyuşmazlığı, birden fazla alt tür ve alt türü olmayan medya kayıtlarını bulun. Tam DB düzeyi koruma uygulanmıyorsa sınırlamayı açıkça raporlayın; trigger tasarımı gerekiyorsa MySQL trigger zamanlaması/atomiklik kurallarını test ederek seçin.

### 7.2 Review/rating ve silme
`rating` nullable olması planlanan içeriğin puansız saklanmasını sağlar. `average_rating` ve `total_vote_count` sadece puanı olan review'lerden hesaplanır. Account silme veya admin media silme gibi kaskat olayları test edin. `REVIEW` tek row/user/media; ayrı `LIBRARY` tablosu eklemeye gerek yok.

### 7.3 Referential actions ve erişim katmanları
8 FK için ON DELETE/UPDATE, UNIQUE, CHECK, NULL değerleri ve negatif test kanıtlarını toplayın. **Uygulama `Admin/Standard`** ile **MySQL GRANT/REVOKE rolleri** farklı gereksinimlerdir; ikisini de teslim edin. App connection test kullanıcılarının ayrıcalığını final ortamı için kısıtlayın.

## 8. Hocanın zorunlu SQL/performans kanıtı

- [ ] 1NF, 2NF, 3NF, BCNF; anahtar/fonksiyonel bağımlılık gerekçesi ve varsa ayrıştırmalar.
- [ ] `CREATE TABLE`, FK/CHECK/UNIQUE, ON DELETE/UPDATE açıklamaları ve ER/relational schema tutarlılığı.
- [ ] En az 2 yararlı VIEW (Ece 1, İdil 1); sorgu ve kullanım kanıtı.
- [ ] DB seviyesinde GRANT/REVOKE: farklı rolün SELECT/INSERT/UPDATE yetkilerini gösteren en az bir olumlu/olumsuz test.
- [ ] Ana işlem tablosunda ≥250.000 satır sentetik REVIEW, bulk/batch yükleme; `SELECT COUNT(*)` ve elapsed time.
- [ ] En az 5 **non-trivial** analitik SQL sorgusu; birlikte 3+ tablo JOIN, subquery, GROUP BY/HAVING ve window türlerini gösteren çeşitlilik.
- [ ] Her önemli sorgu için indeks öncesi/sonrası EXPLAIN (uygunsa EXPLAIN ANALYZE), karşılaştırmalı süre ve plan yorumu.
- [ ] Review ve Media transaction: BEGIN/COMMIT/ROLLBACK örneği, başarısızlıkta yarım kalmış kayıt yok.

## 9. Takvim (21 Kasım–3 Aralık)

| Günler | Ece | İdil | Ortak geçiş |
|---|---|---|---|
| 21–22 Kas | Auth başlat, API v2'yi onayla | Kurulum, branch, katalog başlangıcı | API ve şema sözleşmesi |
| 23–24 Kas | Auth + Review API | Filtreler + detay API | Test fixture ve JSON uyumu |
| 25–26 Kas | Library + public review | Admin CRUD + **Lists başlangıcı** | Session/principal entegrasyon planı |
| 27–28 Kas | Review transaction + 250K batch | **Lists tamamlama**, media/list seed | SQL kısıtları, negatif testler |
| 29–30 Kas | 3 analitik sorgu, index ölçümü | 2 analitik sorgu, index ölçümü | PR merge, temiz kurulum, 5 sorgu |
| 1 Ara | Kendi rapor kanıtları | Kendi rapor kanıtları | Final raporu taslağı |
| 2 Ara | Demo prova | Demo prova | EXPLAIN, rollback ve security göster |
| 3 Ara | Teslim kontrolü | Teslim kontrolü | PDF, kod, SQL, kaynakların yüklenmesi |

**Takvim sıkışık:** işlerin uzaması halinde önce rubric gereksinimlerini ve çekirdek CRUD/transaction'ları bitirin; estetik iyileştirmeleri sona bırakın.

## 10. Entegrasyon ve test matrisi

| Test | Beklenen | Sorumlu |
|---|---|---|
| Kayıt/login/logout | Session oluşur, silinir; yanlış parola 401 | Ece |
| Standard ile Admin POST | 403 ve veri değişmez | Ortak (İdil uygulama, Ece session) |
| Başkasının listesine medya ekleme | 403/404, kayıt eklenmez | İdil |
| Aynı medyayı listeye iki defa ekleme | 409, tek satır kalır | İdil |
| Movie/TV/Book detay | Doğru alt tablo verisi | İdil |
| Admin create başarısız alt tür | ROLLBACK, orphan media yok | İdil |
| Review puan güncelleme | Count değişmez; AVG doğru | Ece |
| Review rating NULL | Puan sayılmaz; library'de görünür | Ece |
| Review transaction başarısızlık | Eski puan/ortalama korunur | Ece |
| SQL kısıt ihlali | CHECK/UNIQUE/FK işlemi reddeder | Ortak |
| 250K+ sorgu + EXPLAIN | Satır sayısı ve indeks etkisi gösterilir | Ortak |

## 11. Final raporu (hocanın zorunlu bölümleri)

1. **Gerçek dünya probleminin tanımı** — Mediary miniworld ve mevcut platform ihtiyacı.
2. **Gereksinim analizi** — Scope In/Out, kullanıcı/administrator iş kuralları.
3. **Kavramsal tasarım** — EER, entity/attributes, disjoint/total, cardinality.
4. **Mantıksal tasarım ve şema diyagramları** — 8 ilişki, PK/FK, 1NF→BCNF.
5. **Tasarımın uyarlanması** — 2/3 katmanlı Spring JDBC mimarisi, işletim sistemi/Java/MySQL/Maven versiyonları, tablo SQL, views, 250K bulk yükleme, index, sorgu maliyeti ve sonuçları, DB GRANT/REVOKE, transaction.
6. **Uygulama tanıtımı ve örnek kullanım** — ekranlar, API ve kullanıcı/admin senaryoları.
7. **Sonuç** — yapılanlar, sınırlamalar, geliştirme önerileri.
8. **Referanslar** — kaynaklar, dokümantasyon ve kullanılan araçlar.

**Sunum/deliverables:** PDF son rapor + tasarım/uyarlama/programların elektronik kopyası + demo. Hocanın rehberindeki son teslim **3 Aralık 2026, 23:59**.

## 12. İdil kendi ChatGPT'siyle çalışırken

Bu PDF ile beraber: `BIL372_Proje_Ara_Raporu.pdf`, `Proje_Tanımı.pdf`, GitHub kaynak kodları, `docs/API_CONTRACT.md` **v2.0**, `PROJECT_TRACKER.md` **v2.0** paylaşılır. **Private GitHub URL'si tek başına dosya erişimi garantilemez.** ChatGPT kodu inceleyebilmeli; gerekirse ilgili kaynak dosyalarını yükleyin. `.env` şifresini asla paylaşmayın.

**Başlangıç talimatı:** “Ben İdil'im. Mediary BIL372 projesinde katalog, filtre, detay, admin ve **Custom Lists** modüllerini geliştiriyorum. Mevcut sekiz tabloya ve API Contract v2'ye bağlı kal. `user/` veya `review/` kodunu benim adıma yazma; authentication uygulamasını Ece geliştiriyor. Her özelliği backend+frontend+SQL testleriyle tamamla ve branch'imde commit/PR planı öner. Şema değişikliği gerekiyorsa önce migration ve diğer geliştiriciyle sözleşme uyumunu belirt.”

## 13. Nihai bitiş denetimi

- [ ] İki geliştirici aynı repo ve API v2'yi kullanıyor; Custom Lists yalnızca İdil'in görevlerinde.
- [ ] Tüm Scope In özellikleri browser + API + MySQL üzerinde test edildi.
- [ ] EER sapmaları ve DB-level sınırlar doğru açıklandı; normalizasyon raporu hazır.
- [ ] 250.000+ işlem kaydı, 5 SQL sorgusu, indeks karşılaştırması, view, GRANT/REVOKE, transaction kanıtları hazır.
- [ ] Rapor 8 başlık, kod/SQL, kurulum komutları, testler ve demo hazır.
- [ ] `.env`, kimlik bilgileri, kişisel dosyalar ve gereksiz derleme çıktıları repo dışında.
