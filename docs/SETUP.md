# Mediary development setup

Use JDK 17, Maven 3.6.3 or newer, and MySQL 8.0.18 or newer.
Run these commands from the `mediary/` project root.

## Fresh-clone setup

1. Start local MySQL on the default port 3306. Open a privileged MySQL client
   from the project root, using `mysql -u root -p` or `sudo mysql` if the server
   uses socket authentication.
2. Run the following in order for a **fresh** installation:

   ```sql
   CREATE DATABASE mediary_db CHARACTER SET utf8mb4;
   SOURCE database/01_schema.sql
   SOURCE database/02_sample_data.sql
   SOURCE database/03_app_account.sql
   SHOW GRANTS FOR 'mediary_user'@'localhost';
   ```

   MySQL reports the generated database password when it creates the account.
   Keep it private. The grant provides `SELECT`, `INSERT`, `UPDATE`, and `DELETE`
   on `mediary_db.*`. If a database or account already exists, inspect and reuse
   it with its existing credentials. The sample-data script inserts another
   copy of the three demo titles if run again.

3. Copy `.env.example` to `.env`, restrict it to your account, and replace the
   placeholder with the password MySQL generated for `mediary_user`:

   ```bash
   cp .env.example .env
   chmod 600 .env
   ```

   The property name is `MEDIARY_DB_PASSWORD`. In `.env`, enter the value
   without surrounding quotes and write any literal backslash as two backslashes.
   You can also set it in the process environment instead of using a file. Keep `.env` out of version
   control. Spring loads it from the project root. Its datasource uses
   `localhost:3306/mediary_db` and `mediary_user`. The database scripts run
   manually because Spring SQL initialization is disabled.

4. Run `mvn spring-boot:run`, open the catalog at `http://localhost:8080`,
   and register a Standard account. After signing in, open `/api/health`
   to check the database connection.

Scripts `04_idil_view_and_analytics.sql`, `05_idil_catalog_list_indexes.sql`,
and the files under `database/ece/` are optional coursework evidence.
The runtime application uses the base tables. Run benchmark and privilege
demonstrations in disposable instances using their documented runners.

## Demo Admin account

Register a dedicated demo account through the application. This uses the
normal BCrypt registration flow. Sign out and, from a privileged MySQL
session for the intended demo schema, inspect and promote that account by
its unique username. Replace `demo_admin` with the username you registered:

```sql
SELECT user_id, username, role FROM mediary_db.app_user WHERE username = 'demo_admin';
UPDATE mediary_db.app_user SET role = 'Admin'
WHERE username = 'demo_admin' AND role = 'Standard';
SELECT user_id, username, role FROM mediary_db.app_user WHERE username = 'demo_admin';
```

Verify the first query identifies the intended Standard user and the update
changes exactly one row. Sign in again to load the new role, then open
Admin Studio. The application role lives in `app_user.role`. The database
connection still uses the same local `mediary_user` account.

## MySQL integration tests

Run `mvn clean test` for the tests that require no MySQL connection. The
admin, authentication, custom list, reviews, and media analytics database tests are skipped
unless `MEDIARY_TEST_DB_PASSWORD` is set in the process environment.

Run the full suite with `bash scripts/test-with-mysql.sh` from the project root.
The runner requires local MySQL 8 server and client binaries. It starts a
separate loopback-only MySQL instance with its own data directory and socket,
loads the schema and sample data into `mediary_test_db`, and runs
`mvn clean test`. The server shuts down when the runner exits. The runner reports
the temporary directory containing its files and logs. Set
`MEDIARY_TEST_DB_PORT` to an unused port to override the default of 33317.
Additional arguments are passed to Maven.

The test datasource always opens `mediary_test_db` as `mediary_test_user`
and verifies both on connection. The runner grants that account permissions
only in the test schema. The normal Spring datasource URL and credentials
are ignored by these database tests.
