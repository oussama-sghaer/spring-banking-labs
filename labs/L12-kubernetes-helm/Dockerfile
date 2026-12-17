# Lab 12 workload image (provided). Build: ./gradlew :L12-kubernetes-helm:bootJar, then
#   docker build -t l12-account-info:1.0.0 labs/L12-kubernetes-helm
# Runs as a non-root user with numeric id (runAsNonRoot can verify it) and gives group 0 the same rights as the
# user, so OpenShift's random UID (always in group 0) can run it too.
FROM eclipse-temurin:21.0.13_9-jre-noble
WORKDIR /app
COPY build/libs/account-info.jar /app/account-info.jar
RUN chgrp -R 0 /app && chmod -R g=u /app
USER 10001:0
EXPOSE 8080
# The JVM sizes its heap from the container memory limit; 75% leaves room for metaspace and threads.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Djava.io.tmpdir=/tmp", "-jar", "/app/account-info.jar"]
