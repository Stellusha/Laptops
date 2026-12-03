# ---------- етап 1: компилиране с Maven ----------
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
# първо само pom.xml - зависимостите се кешират, докато той не се промени
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# ---------- етап 2: малък образ само с JRE ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

# приложението не се изпълнява като root
RUN useradd --system --uid 1001 --no-create-home tracker \
    && mkdir /data && chown tracker /data
COPY --from=build /build/target/laptop-tracker.jar /app/laptop-tracker.jar

USER tracker
ENV SPEC_CACHE=/data/spec_cache.txt \
    TZ=Europe/Sofia \
    HTTP_PORT=8080 \
    JAVA_TOOL_OPTIONS="-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -XX:MaxRAMPercentage=75"
VOLUME /data
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=6s --start-period=40s --retries=3 \
    CMD ["java", "-jar", "/app/laptop-tracker.jar", "health"]

ENTRYPOINT ["java", "-jar", "/app/laptop-tracker.jar"]
CMD ["serve"]
