# 1. The site
FROM node:22-alpine AS web
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web/ ./
RUN npm run build

# 2. The app, with the site inside. The tests need a database, so they run in CI and not here.
FROM maven:3.9-eclipse-temurin-21 AS app
WORKDIR /src
COPY pom.xml ./
COPY engine/ engine/
COPY app/ app/
COPY --from=web /web/dist/ app/src/main/resources/static/
RUN mvn -B -DskipTests package

# 3. Only what is needed to run
FROM eclipse-temurin:21-jre-alpine
RUN adduser -S -H auction
USER auction
COPY --from=app /src/app/target/live-auction.jar /app/live-auction.jar
EXPOSE 8080
HEALTHCHECK --interval=5s --timeout=3s --start-period=60s --retries=5 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PORT:-8080}/actuator/health" || exit 1
# No shell in between, so that "docker stop" reaches Java and the app can finish its requests.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/live-auction.jar"]
