FROM gradle:9.9.3-jdk25-noble AS distribution
ARG TARGETARCH
WORKDIR /workspace
COPY --chown=gradle:gradle gradlew settings.gradle.kts build.gradle.kts settings-gradle.lockfile ./
COPY --chown=gradle:gradle gradle/ gradle/
COPY --chown=gradle:gradle backend/ backend/
RUN chmod +x gradlew && ./gradlew --no-daemon :backend:offline-runner:installDist
RUN set -eu; \
    case "$TARGETARCH" in \
      amd64) platform=linux-x86-64 ;; \
      arm64) platform=linux-aarch64 ;; \
      *) echo "Unsupported competition architecture: $TARGETARCH" >&2; exit 1 ;; \
    esac; \
    distribution=/workspace/backend/offline-runner/build/install/framesync-offline/lib; \
    mkdir -p /runtime/lib /runtime/extracted; \
    for file in "$distribution"/*.jar; do \
      case "$file" in \
        */ortools-linux-*.jar|*/ortools-darwin-*.jar|*/ortools-win32-*.jar) ;; \
        *) cp "$file" /runtime/lib/ ;; \
      esac; \
    done; \
    cd /runtime/extracted; \
    jar xf "$distribution"/ortools-"$platform"-*.jar "ortools-$platform"; \
    mv "ortools-$platform" /runtime/native; \
    test -f /runtime/native/libjniortools.so

FROM eclipse-temurin:25.0.5.1_2-jre-noble
WORKDIR /opt/framesync
COPY --from=distribution --chown=10000:10000 /runtime/lib/ ./lib/
COPY --from=distribution --chown=10000:10000 /runtime/native/ ./native/
COPY LICENSE ./LICENSE
USER 10000:10000
ENTRYPOINT ["java", "-Xms32m", "-Xmx384m", "-XX:ActiveProcessorCount=2", "-Djava.library.path=/opt/framesync/native", "-cp", "/opt/framesync/lib/*", "com.framesync.offline.OfflineRunner"]
