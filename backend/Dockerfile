# Runtime image for the backend. Build the distribution first (it needs the Android-capable Gradle setup of this repository):
#   ./gradlew :backend:installDist
#   docker build -f backend/Dockerfile -t recovered-fitness-backend backend
# Status: written but NOT built or run in the authoring environment (no container daemon was available).
FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 --no-create-home backend
WORKDIR /opt/backend
COPY build/install/backend/ /opt/backend/
USER 10001
EXPOSE 8080
ENV PORT=8080 BIND_HOST=0.0.0.0
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/${PORT} && printf 'GET /health/ready HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q ' 200 ' <&3"]
ENTRYPOINT ["/opt/backend/bin/backend"]
