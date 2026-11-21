# Mediary — BIL372 Database Systems

Starter for a **web application** using Spring Boot, Spring JDBC (JDBC), MySQL 8.0, Bootstrap and Thymeleaf. **This is a scaffold, not the finished assignment.**

## Prerequisites
- Java 17+, Maven 3.6.3+, MySQL 8.0
- On Ubuntu: `java -version`, `mvn -version`, `mysql --version`.

## Setup
1. Start MySQL; log in as a privileged user: `sudo mysql` (or `mysql -u root -p`).
2. Inside the MySQL client run `SOURCE /absolute/path/to/mediary-starter/database/01_schema.sql;`.
3. Run `SOURCE /absolute/path/to/mediary-starter/database/02_sample_data.sql;` once.
4. Edit `database/03_app_account.sql` to replace its example password; run it as admin.
5. In a terminal export matching variables:
   ```bash
   export DB_USER=mediary_app
   export DB_PASSWORD='your_local_password'
   mvn spring-boot:run
   ```
   (If your MySQL account uses a host other than `localhost`, adjust account grants.)
6. Open http://localhost:8080 and http://localhost:8080/api/health.
   The health endpoint should return `{"app":"mediary","database":"connected"}`.

## Notes
- `01_schema.sql` does not automatically run at startup: run it explicitly once.
- `02_sample_data.sql` inserts three sample media; it is not rerunnable without duplicates.
- The initial `03_app_account.sql` is a **local development account**, not the database-level admin/standard role model required in final submission.
- No login, admin protections, or production readiness are implemented yet. Do not deploy to the internet as-is.
- Current application has a simple media search page and `/api/media` plus `/api/health` endpoints only.
- The EER total/disjoint specialization rule needs further enforcement; a foreign key alone cannot enforce it.
- Run future data loads and schema changes against a disposable local DB first.

See `docs/TEAM_SPLIT.md` for parallel development and course deliverables.
