# Mediary — BIL372 Database Systems

Mediary is a film, TV, and book catalog with search and filters, media details,
reviews and ratings, a personal library, and custom lists. Application admins
can create, edit, and delete catalog entries. The application uses Java 17,
Spring Boot, Spring JDBC, MySQL 8, Thymeleaf, and Bootstrap.

## Run Mediary locally

Follow the [fresh-clone setup](docs/SETUP.md#fresh-clone-setup) to create
`mediary_db`, load the schema and demo titles, provision the local
`mediary_user` database account, and set `MEDIARY_DB_PASSWORD`. The guide also
shows how to provision an [application Admin](docs/SETUP.md#demo-admin-account).

Start the application with `mvn spring-boot:run` and open
[the catalog](http://localhost:8080). Register and sign in to use reviews,
My Library, and My Lists. The signed-in
[health endpoint](http://localhost:8080/api/health) checks the database connection.

## Tests and database evidence

- [Isolated MySQL integration tests](docs/SETUP.md#mysql-integration-tests)
- [Ece’s review analytics and transaction evidence](docs/ECE_DB_EVIDENCE.md)
- [İdil’s catalog and list analytics](docs/IDIL_DB_EVIDENCE.md)
- [MySQL privilege demonstration](docs/MYSQL_PRIVILEGE_EVIDENCE.md)
