# Production image: Spring Boot native executable (GraalVM), tiny runtime.
# Starts in ~1 s and fits comfortably in a 512 MB free instance.

FROM ghcr.io/graalvm/native-image-community:21 AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -B -q -Pnative dependency:go-offline
COPY src src
RUN ./mvnw -B -Pnative -DskipTests native:compile

# Slim Debian runtime: provides glibc + zlib that the native executable links against.
FROM debian:bookworm-slim
RUN useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=build /app/target/fintrack-api /app/fintrack-api
USER 10001
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["/app/fintrack-api"]
