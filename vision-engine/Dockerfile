FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY src/ src/
RUN javac -Xlint:all -d out src/*.java
FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends tesseract-ocr libpostgresql-jdbc-java fonts-dejavu-core && rm -rf /var/lib/apt/lists/* && useradd -r -u 10001 vision && mkdir -p /data/inbox /data/audit && chown -R vision /data
COPY --from=build /build/out /app
USER 10001
ENTRYPOINT ["java","-Djava.awt.headless=true","-Xmx256m","-cp","/app:/usr/share/java/postgresql.jar"]
CMD ["QueueWorker"]
