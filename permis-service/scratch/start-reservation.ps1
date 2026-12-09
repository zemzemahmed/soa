$env:DB_URL = 'jdbc:postgresql://localhost:5432/reservations'
$env:DB_USER = 'reservations'
$env:DB_PASSWORD = 'reservations'
$env:SPRING_PROFILES_ACTIVE = 'default'
$env:PERMIS_URL = 'http://localhost:8081/ws'
Set-Location C:\verification\soa\reservation-service
.\mvnw.cmd spring-boot:run
