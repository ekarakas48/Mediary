# Mediary - Development Environment

## Required Software

- Java JDK: 17
- Apache Maven: 3.x
- MySQL Server: 8.0
- Git
- Visual Studio Code

## Backend

- Spring Boot: 3.5.16
- Spring Web
- Spring JDBC
- Spring Thymeleaf
- MySQL Connector/J

Backend dependencies are managed by Maven
through pom.xml.

## Frontend

- HTML5
- CSS3
- JavaScript
- Bootstrap 5

## Installation

### 1. Check Java
java -version

### 2. Check Maven
mvn -version

### 3. Check MySQL
mysql --version

### 4. Install Project Dependencies
mvn dependency:resolve

### 5. Run Application
mvn spring-boot:run

## MySQL integration tests

Run `mvn clean test` for the tests that require no MySQL connection. The
admin, custom list, reviews, and media analytics database tests are skipped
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
