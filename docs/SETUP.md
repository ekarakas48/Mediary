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