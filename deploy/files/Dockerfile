# Gradle runs on the computer of the developer, so this small server only copies the result.
FROM eclipse-temurin:25.0.5.1_2-jre-noble
RUN useradd --system --uid 10001 jobhunter
# Some libraries in the cache of Gradle can be read only by their owner, and jobhunter is not the owner.
COPY --chmod=755 server /app
USER jobhunter
# With this heap the server takes about 320 MB under load.
ENV HOST=0.0.0.0 \
    JAVA_OPTS="-Xmx256m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["/app/bin/server"]
