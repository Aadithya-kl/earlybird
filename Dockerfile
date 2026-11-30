# syntax=docker/dockerfile:1
#
# EarlyBird's production image (spec section 10). Built in CI only: the laptop doesn't run Docker.
#
# Stage 1 builds the jar with the Maven wrapper. It runs on the build machine's own architecture
# ($BUILDPLATFORM): a jar is the same everywhere, so an arm64 image doesn't need a slow emulated Maven build.
# Stage 2 is the small runtime image, one per target architecture (amd64 for Render, arm64 for Oracle later).

FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
# Maven Central sometimes answers 429 to GitHub's shared runners, and the cache below starts empty on each of them
# (issue #49). Trying again a little later gets through, so each Maven step gets three more tries.
# Dependencies in their own layer, so source-only changes don't download them again.
RUN --mount=type=cache,target=/root/.m2 \
    for pause in 30 60 120 none; do \
      ./mvnw -B -ntp -q dependency:resolve dependency:resolve-plugins && break; \
      [ "$pause" = none ] && exit 1; \
      echo "Maven download failed; trying again in $pause s (issue #49)"; sleep "$pause"; \
    done
COPY src/ src/
# Tests ran in CI before this image is built.
RUN --mount=type=cache,target=/root/.m2 \
    for pause in 30 60 120 none; do \
      ./mvnw -B -ntp -q -DskipTests package && break; \
      [ "$pause" = none ] && exit 1; \
      echo "Maven build failed; trying again in $pause s (issue #49)"; sleep "$pause"; \
    done \
    && java -Djarmode=tools -jar target/earlybird.jar extract --layers --destination target/extracted

FROM eclipse-temurin:25-jre
# The commit this image was built from, shown on /actuator/info. deploy.yml passes it; other builds say dev.
ARG GIT_COMMIT=dev
RUN groupadd --system earlybird && useradd --system --gid earlybird --home-dir /app --no-create-home earlybird
WORKDIR /app
# Boot's layers, least to most often changed, so a code change ships only the last small layer.
COPY --from=build /src/target/extracted/dependencies/ ./
COPY --from=build /src/target/extracted/spring-boot-loader/ ./
COPY --from=build /src/target/extracted/snapshot-dependencies/ ./
COPY --from=build /src/target/extracted/application/ ./
USER earlybird

# Sized for Render's free instance: 512 MB and a tenth of a CPU (spec section 4). TieredStopAtLevel=1 keeps
# only the quick JIT compiler: less compiling on a tenth of a CPU.
# Memory (issue #63): production uses ~120 MB outside the heap, so the heap gets 40% (~205 MB, over 3x what it holds
# after a collection) and native buffers 64 MB, keeping the whole process well under 512 MB; above that Render kills
# it without a word. MALLOC_ARENA_MAX stops glibc from giving busy threads malloc arenas of their own.
ENV GIT_COMMIT=${GIT_COMMIT} \
    SPRING_PROFILES_ACTIVE=prod \
    MALLOC_ARENA_MAX=2 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=40 -XX:MaxDirectMemorySize=64m -XX:+UseSerialGC -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -Xss512k -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1"
EXPOSE 8080
# Render sets PORT; application.yml binds server.port to it. Native access is for Kafka's zstd library.
# Boot's extract keeps the uber jar's name, so the application layer holds earlybird.jar (pom.xml's finalName).
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "earlybird.jar"]
