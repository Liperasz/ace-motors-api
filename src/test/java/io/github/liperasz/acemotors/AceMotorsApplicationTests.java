package io.github.liperasz.acemotors;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

// Sobe o contexto inteiro contra o MySQL descartável (não usa o banco do compose nem o .env)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(locations = "classpath:test.properties")
class AceMotorsApplicationTests {

    @Test
    void contextLoads() {
    }

}
