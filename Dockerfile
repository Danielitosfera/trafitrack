# Para subir TrafiTrack a Render / Railway / Fly.io (la plataforma da HTTPS y el puerto en $PORT).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/trafitrack-0.1.0.jar app.jar
ENV JAVA_OPTS="-Xms48m -Xmx512m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
EXPOSE 8080
CMD ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
