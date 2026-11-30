# limit-engine runtime image. Build the jar first (make bench-up does both):
#   ./mvnw -pl limit-engine -am -DskipTests package
# Same JDK build (Temurin 21.0.13.1+2) as the development machine, JRE only.
FROM eclipse-temurin:21.0.13.1_2-jre-noble

RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY target/limit-engine-*.jar app.jar
USER app

EXPOSE 8081
# JAVA_OPTS is set per environment (compose) so benchmark runs can record exact JVM flags.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
