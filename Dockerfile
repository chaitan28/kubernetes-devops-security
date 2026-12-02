

FROM eclipse-temurin:21-jre

WORKDIR /app

# Create non-root application user and group
RUN groupadd --gid 10001 appgroup && \
    useradd --uid 10001 \
            --gid 10001 \
            --no-create-home \
            --shell /usr/sbin/nologin \
            appuser

# Copy Spring Boot application
COPY --chown=10001:10001 target/numeric-0.0.1.jar app.jar

# Application port
EXPOSE 8080

# Run as non-root user
USER 10001:10001

ENTRYPOINT ["java", "-jar", "app.jar"]

