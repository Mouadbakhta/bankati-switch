# syntax=docker/dockerfile:1.7
# Image de issuer-service (port 8085). Contexte = racine de cartati-equipe-c, contexte nommé « socle » =
# racine de cartati-socle (cartati-commons compilé pendant le build, jamais copié dans ce dépôt) :
#   docker build -f issuer-service/Dockerfile --build-context socle=../cartati-socle -t cartati/issuer-service .
# Dans l'environnement commun : cd cartati-socle/infra && COMPOSE_PROFILES=equipe-c docker compose up -d --build
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
# 1. cartati-commons (et le pom parent du socle) installés dans le cache Maven de l'image de build
COPY --from=socle pom.xml /socle/pom.xml
COPY --from=socle cartati-commons /socle/cartati-commons
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -N -f /socle/pom.xml install \
 && mvn -q -B -f /socle/cartati-commons/pom.xml install -DskipTests
# 2. Le service. Les tests tournent en CI (mvn verify), pas ici.
COPY pom.xml ./
COPY issuer-service ./issuer-service
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -pl issuer-service -am package -DskipTests \
 && cp issuer-service/target/issuer-service-*.jar /app.jar \
 && java -Djarmode=layertools -jar /app.jar extract --destination /layers

# Image d'exécution minimale (JRE seul, pas de Maven ni de sources).
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S cartati && adduser -S -G cartati cartati
WORKDIR /app
# Couches de la moins à la plus souvent modifiée : un changement de code ne recopie pas les dépendances.
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
# Jamais root dans le conteneur.
USER cartati
EXPOSE 8085
# Mémoire (CFL-50) : le tas suit la limite du conteneur, mais à 55 % (et non 75 %), métaspace plafonné ; à 75 %,
# tas + hors-tas dépassaient 512 Mo sous charge et le noyau tuait la JVM (SIGKILL, sans OutOfMemoryError).
# Pas de plafond du cache de code : réduit, il déclenche des GC complets répétés (« CodeCache GC Threshold »).
# En cas d'OutOfMemoryError, le processus s'arrête et Docker le relance.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=55 -XX:MaxMetaspaceSize=160m -XX:+ExitOnOutOfMemoryError"
# Sonde de disponibilité Actuator : utilisée par depends_on (service_healthy) et par autoheal.
HEALTHCHECK --interval=10s --timeout=3s --start-period=90s --retries=5 \
  CMD wget -qO- http://localhost:8085/actuator/health/readiness > /dev/null || exit 1
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
