FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build
WORKDIR /workspace
COPY . .
RUN chmod +x ./gradlew && ./gradlew --no-daemon :backend:bootstrap:bootJar

FROM eclipse-temurin:25.0.5.1_2-jre-noble AS runtime
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 framesync \
    && useradd --system --uid 10001 --gid framesync --home-dir /app --shell /usr/sbin/nologin framesync
WORKDIR /app
COPY --from=build /workspace/backend/bootstrap/build/libs/framesync-bootstrap.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
