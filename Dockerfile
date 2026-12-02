# estágio de build: baixa as dependências e gera o .jar
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app

# o pom.xml é copiado antes do código para o Docker reaproveitar a camada das dependências
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -q dependency:go-offline

# os testes sobem um MySQL próprio (Testcontainers, precisa de Docker), por isso ficam de fora do build da imagem
COPY src src
RUN ./mvnw -q package -DskipTests

# estágio final: só o JRE e o .jar
FROM eclipse-temurin:17-jre
WORKDIR /app

# horário dos logs; o "dia" de cupons, filtros e relatórios vem do BUSINESS_ZONE da aplicação
ENV TZ=America/Sao_Paulo

# a API roda sem privilégio de root; só a pasta das imagens é dela
RUN groupadd --system app && useradd --system --gid app --no-create-home app \
    && mkdir -p /app/uploads && chown app:app /app/uploads

COPY --from=build /app/target/*.jar app.jar

USER app

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
