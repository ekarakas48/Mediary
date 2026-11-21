# MEDIARY — Ortak Proje Takip Listesi (v2.0)

**Ekip:** Ece Karakaş + İdil Tolunay  
**Ders:** BIL372 Veritabanı Sistemleri  
**Final teslim:** 3 Aralık 2026, 23:59  
**Tek gerçek iş listesi:** Bu dosya; [ ] → [x] yalnızca kod + test + kanıt bitince.

> **Yeni iş bölümü:** Ece = Authentication + Reviews + Personal Library + Review Transaction. **İdil = Catalog + Search + Details + Admin + Custom Lists + Media Transaction.** Eski dosyalarda “Custom Lists = Ece” yazıyorsa geçersizdir.

## Mevcut başlangıç (gerçekleşti)
- [x] Spring Boot + MySQL yerelde çalışıyor; `GET /api/media` ve başlık araması demo olarak doğrulandı (Ece).
- [x] 8 tablo ve 8 FK oluşturuldu; Inception, Breaking Bad, Dune seed edildi (Ece).
- [x] Private Mediary GitHub deposu ve ilk push; Ece feature branch'i oluşturuldu.
- [ ] İdil daveti kabul etti, clone etti, kendi MySQL'inde çalıştırdı ve `feature/idil-catalog` branch'ini açtı.
- [ ] `docs/API_CONTRACT.md` v2.0 ve bu tracker `main` branch'ine PR ile eklendi; iki kişi onayladı.

## Önce ortak kararlar (21–22 Kasım)
- [ ] **Ortak** — Mevcut SQL şema ve endpoint/JSON sözleşmesini sabitleyin. Şema değişikliğini migration dosyası ve PR olmadan yapmayın.
- [ ] **Ortak** — Oturum: server-side session, güvenli hash, rol kontrolü, CSRF koruması. Test kullanıcılarının oluşturulma yolu ve kimliği servisler arasında net olsun.
- [ ] **Ortak** — `review.status` ve `rating` kuralları: nullable rating; tür uyumlu plan durumu; oy ortalaması yalnızca NOT NULL puanlara göre.
- [ ] **Ortak** — EER total/disjoint subtype kısıtlarının uygulama transaction'ı ve ayrıca bütünlük denetimi/DB düzeyi önlemlerle nasıl gösterileceğini kararlaştırın.

## Ece — Authentication, Review ve Personal Library

| Bitti | Son hedef | Görev ve tamamlanma kanıtı |
|---|---|---|
| [ ] | 23 Kas | `POST /api/auth/register`, password hashing, username/email UNIQUE; başarı, hatalı veri ve duplicate testleri. |
| [ ] | 23 Kas | Login/me/logout, session cookie, unauthorized `401`, güvenli CSRF akışı; 4 endpoint testleri. |
| [ ] | 24 Kas | `POST/PUT/DELETE /api/reviews`: owner check, 1–10/null, unique (user,media), valid/invalid testler. |
| [ ] | 25 Kas | `GET /api/library?status=` ve kullanıcı kütüphanesi ekranı; mevcut kullanıcının verisi, 4 status filtresi. |
| [ ] | 26 Kas | `GET /api/media/{id}/reviews`: kamuya açık yorumu göster, puansız/plan kayıtlarını yayınlama. İdil'e örnek yanıt ilet. |
| [ ] | 27 Kas | Review transaction: yeni/değişen/silinen/null rating için `AVG`, `COUNT`; rollback ve eşzamanlılık testi; cascade account deletion tutarlılığı. |
| [ ] | 28 Kas | Kullanıcı + REVIEW üretimi: en az **250.000 geçerli review satırı** için batch loader; PK/FK/UNIQUE bütünlüğü ve yükleme süresi kanıtı. |
| [ ] | 30 Kas | **3 analitik SQL sorgusu**, kendi sorgularında `EXPLAIN ANALYZE`/EXPLAIN ve indeks önce/sonra ölçümü, 1 view. |
| [ ] | 1 Ara | Auth/Review/Library test matrisi ve rapor bölümü (SQL, ekran, mimari, ölçüm) tamam. |

## İdil — Catalog, Admin ve Custom Lists

| Bitti | Son hedef | Görev ve tamamlanma kanıtı |
|---|---|---|
| [ ] | 22 Kas | Repo clone, yerel MySQL/Java/Maven/.env, SQL schema+seed; `/api/media` JSON ve ana sayfa çalışır. |
| [ ] | 24 Kas | `GET /api/media` q/type/genre/year/min rating/sort/limit filtrelerini parametrik SQL + allowlist sort ile geliştir, UI testleri. |
| [ ] | 25 Kas | `GET /api/media/{id}` detay; Movie/TV_Show/Book subtype JOIN; üç tür için örnek test. |
| [ ] | 26 Kas | Admin create/update/delete media; `@Transactional` media+subtype, rollback ve yalnız Admin erişimi. |
| [ ] | 26 Kas | **Custom Lists**: `GET/POST/PUT/DELETE /api/lists`; kullanıcıya ait liste ve list UI. |
| [ ] | 27 Kas | **List Items**: `GET/POST/DELETE /api/lists/{id}/items`; duplicate `409`, FK cascade, başka kullanıcının listesi `403/404`. |
| [ ] | 28 Kas | Medya ve list örnek verileri + batch loader; 3 subtype için geçerli `media_type` ve FK eşleşmeleri. |
| [ ] | 30 Kas | **2 analitik SQL sorgusu**, katalog/liste indeks karşılaştırmaları, 1 view; plan ve ölçüm ekranları. |
| [ ] | 1 Ara | Catalog/Admin/Lists test matrisi, rapor bölümü, UI ekran görüntüleri. |

## İkinizin de yapacağı zorunlu DB ve entegrasyon işleri
- [ ] **25–27 Kas / Ortak:** EER + relational schema + 1NF, 2NF, 3NF, BCNF; tablo bazında fonksiyonel bağımlılıklar ve gerekçe.
- [ ] **27–29 Kas / Ortak:** CHECK, UNIQUE, FK, ON DELETE/UPDATE kurallarına negatif/pozitif testler; Media total+disjoint sınırlarını test ve raporla.
- [ ] **27–29 Kas / Ortak:** SQL düzeyinde **GRANT/REVOKE** (uygulama Admin/Standard kontrolünden ayrı), en az iki rol örneği ve kanıt.
- [ ] **28–30 Kas / Ortak:** Toplamda ≥5 non-trivial analitik sorgu; en az 3 tablo JOIN, subquery, GROUP BY/HAVING ve/veya window uygulamaları kapsansın.
- [ ] **28–30 Kas / Ortak:** En az 250.000 **ana işlem tablosu** satırı, bulk insert, indeks olmayan/olan EXPLAIN/ölçüm, veri sayısı kanıtları.
- [ ] **29 Kas / Ortak:** Entegrasyon A: Ece session auth + İdil Admin/Lists; guest/Standard/Admin, owner tests.
- [ ] **30 Kas / Ortak:** Entegrasyon B: medya detay + public reviews + library + search; clean clone/SQL reset/test.
- [ ] **1 Ara / Ortak:** Final raporu: gerçek dünya problemi, gereksinim, EER, mantıksal tasarım + normalizasyon, uyarlama/ortam, views/index/data/query cost, uygulama ekranları, sonuç, referanslar.
- [ ] **2 Ara / Ortak:** Demo provası; uygulama akışı + 250K + batch + EXPLAIN + rol kontrolü + transaction rollback; tüm SQL ve ekran görüntüsü paketle.
- [ ] **3 Ara 23:59 / Ortak:** Nihai PDF ve tüm kaynak/SQL/sentetik veri üretici betikleri teslim; tag/commit ID kaydet.

## API ve dosya sahipliği
- **Ece:** `src/main/java/com/mediary/user/`, `review/`, ilgili ekranlar; public reviews endpoint'i Ece'ye ait.
- **İdil:** `media/`, `admin/`, `customlist/`, ilgili ekranlar; `/api/lists*` İdil'e ait.
- **Ortak değişiklik gerektirir:** `database/01_schema.sql`, `pom.xml`, `application.properties`, API contract, ortak layout, auth entegrasyon noktaları.
- `main` kararlı olsun; feature branch → test → PR → main. `.env` hiçbir koşulda commit edilmez.

## Günlük 10 dakikalık kontrol
- Ece: biten / yarın / engel / commit veya PR: __________
- İdil: biten / yarın / engel / commit veya PR: __________
- Ortak arayüzde değişiklik oldu mu? ________  API v2 ile uyum? ________
