FROM node:22-alpine AS frontend
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS backend
WORKDIR /build
COPY backend/pom.xml ./
RUN mvn -B dependency:go-offline
COPY backend/src ./src
COPY --from=frontend /web/dist ./src/main/resources/static
RUN mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-jammy
RUN useradd --system --uid 10001 rewind
WORKDIR /app
COPY --from=backend /build/target/rewind-tickets-1.0.0.jar app.jar
ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 10000
USER rewind
ENTRYPOINT ["java","-XX:MaxRAMPercentage=65","-jar","app.jar"]
