# 1단계: jar를 층(layer)별 폴더로 풀어 놓는다. 이 단계는 최종 이미지에 남지 않는다.
FROM eclipse-temurin:21-jre AS builder
WORKDIR /builder

# 러너(또는 내 PC)가 ./gradlew build로 미리 만들어 둔 jar를 가져온다.
ARG JAR_FILE=build/libs/*.jar
COPY ${JAR_FILE} application.jar

# 라이브러리와 내 코드를 서로 다른 폴더로 나눠 푼다.
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# 2단계: 실제로 실행되는 이미지
FROM eclipse-temurin:21-jre
WORKDIR /application

# 관리자(root)가 아닌 전용 계정으로 실행한다.
RUN groupadd --system ttuk && useradd --system --gid ttuk --no-create-home ttuk

# 잘 안 바뀌는 것부터 복사한다. 바뀌지 않은 층은 다시 올리지 않는다.
COPY --from=builder /builder/extracted/dependencies/ ./
COPY --from=builder /builder/extracted/spring-boot-loader/ ./
COPY --from=builder /builder/extracted/snapshot-dependencies/ ./
COPY --from=builder /builder/extracted/application/ ./

USER ttuk
EXPOSE 8080

# 어디서 실행하든 JVM 시간대는 Asia/Seoul
ENTRYPOINT ["java", "-Duser.timezone=Asia/Seoul", "-jar", "application.jar"]