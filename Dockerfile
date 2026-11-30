# One runtime image recipe for every Spring Boot service; compose passes MODULE as a build arg.
# Build the jars first (make up-all does both):  ./mvnw -B -DskipTests package
FROM eclipse-temurin:21.0.13.1_2-jre-noble

ARG MODULE
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY ${MODULE}/target/${MODULE}-0.1.0-SNAPSHOT.jar app.jar
# Kafka Streams keeps local state under /app/state (analytics-streams); harmless for the others.
RUN mkdir -p /app/state && chown app:app /app/state
USER app

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
