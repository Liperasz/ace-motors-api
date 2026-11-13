# estágio de build: baixa as dependências e gera o .jar
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app

# o pom.xml é copiado antes do código para o Docker reaproveitar a camada das dependências
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -q dependency:go-offline

# o teste de contexto precisa do MySQL no ar, por isso fica de fora do build da imagem
COPY src src
RUN ./mvnw -q package -DskipTests

# estágio final: só o JRE e o .jar
FROM eclipse-temurin:17-jre
WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
