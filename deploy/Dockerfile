# Garlic 서버. 실행 파일(garlic.jar)은 밖에서 만들어 넣는다. 서버에서 빌드하지 않는다.
FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home garlic
# release.properties 는 이 판에 든 합친 PR 목록이다. deploy/pack.sh가 만든다. 서버가 뜰 때 이어진 할 일을 끝낸다(결정 #22).
COPY garlic.jar release.properties /app/
USER garlic
ENV JAVA_OPTS="-Xmx512m"
ENV GARLIC_RELEASE_FILE=/app/release.properties
EXPOSE 8080
# 뒤에 붙인 값은 서버에 그대로 넘긴다. 예: docker compose run --rm garlic owner --project game --name kim
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/garlic.jar \"$@\"", "--"]
