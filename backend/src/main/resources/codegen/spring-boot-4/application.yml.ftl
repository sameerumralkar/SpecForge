spring:
  application:
    name: ${project.artifactId}
<#if features.jpa>
  datasource:
    # In-memory database for local runs; point this at your real database.
    url: jdbc:h2:mem:${project.artifactId};DB_CLOSE_DELAY=-1
    username: sa
    password: ""
  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: update
<#if model.database??>
  # Locally (H2) Hibernate makes the tables; the ${model.database.label} schema runs with the "${model.database.profile}" profile.
  flyway:
    enabled: false
</#if>
</#if>
<#if model.libraries.cache>
  cache:
    # The enrich steps' GET calls (see the client classes).
    caffeine:
      spec: maximumSize=10000,expireAfterWrite=10m
</#if>
<#if features.kafka>
  kafka:
    bootstrap-servers: localhost:9092
</#if>
<#if features.jms>
  artemis:
    broker-url: tcp://localhost:61616
</#if>
<#if features.amqp>
  rabbitmq:
    host: localhost
    port: 5672
</#if>
<#if model.libraries.actuator>

management:
  endpoints:
    web:
      exposure:
        include: health,info
</#if>
<#if model.libraries.openApiUi>

springdoc:
  swagger-ui:
    path: /swagger-ui.html
</#if>
<#if features.clients>

# Base URLs of the services the enrich rules call.
clients:
<#list model.clients as c>
  ${c.serviceName}:
    base-url: http://localhost:8081
</#list>
</#if>
<#if features.camel>

camel:
  main:
    name: ${project.artifactId}
  # A route whose broker is not reachable yet keeps retrying in the background instead of stopping the application.
  routecontroller:
    enabled: true
    back-off-delay: 5000
</#if>
<#if features.jpa && model.database??>

---
# The designed ${model.database.label} database: run with --spring.profiles.active=${model.database.profile}. Flyway creates the
# schema from src/main/resources/db/migration (the database design); Hibernate only uses it.
spring:
  config:
    activate:
      on-profile: ${model.database.profile}
  datasource:
    url: ${r"${DB_URL:"}${model.database.jdbcUrl}}
    username: ${r"${DB_USERNAME:"}${project.artifactId?replace("-", "_")}}
    password: ${r"${DB_PASSWORD:}"}
  jpa:
    hibernate:
      ddl-auto: none
  flyway:
    enabled: true
</#if>
