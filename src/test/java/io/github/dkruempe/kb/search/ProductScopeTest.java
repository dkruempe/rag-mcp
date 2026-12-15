package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProductScopeTest {

    @Test
    void detectsTheSingleProductAQuestionNames() {
        assertThat(ProductScope.detectProducts("How do I lock a table in Db2?"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts("How does a Spring Batch step fail?"))
                .containsExactly("spring-batch");
        assertThat(ProductScope.detectProducts("EXEC CICS LINK with a COMMAREA"))
                .containsExactly("cics");
        assertThat(ProductScope.detectProducts("JCL job step return codes"))
                .containsExactly("zos");
    }

    @Test
    void detectsNoProductForAGenericQuestion() {
        assertThat(ProductScope.detectProducts("How do I lock a table explicitly?")).isEmpty();
        assertThat(ProductScope.detectProducts("")).isEmpty();
        assertThat(ProductScope.detectProducts(null)).isEmpty();
    }

    @Test
    void detectsAProductFromStrongTechnicalSignalsEvenWithoutItsName() {
        assertThat(ProductScope.detectProducts("Why does SQLCODE -803 appear on insert?"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts("SYSCAT.TABLES row size and tablespace"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts("DFHCOMMAREA layout in a COMMAREA"))
                .containsExactly("cics");
        assertThat(ProductScope.detectProducts("CSECT and DSECT addressability"))
                .containsExactly("hlasm");
        assertThat(ProductScope.detectProducts("WORKING-STORAGE section COMP-3 field"))
                .containsExactly("cobol");
    }

    @Test
    void genericTableAndLockVocabularyStaysUnscoped() {
        // "lock table" and "isolation level" exist in several products; scoping
        // on them would silently pick the wrong manual.
        assertThat(ProductScope.detectProducts("How do I lock a table explicitly?")).isEmpty();
        assertThat(ProductScope.detectProducts("Which isolation level prevents dirty reads?"))
                .isEmpty();
    }

    @Test
    void reportsAmbiguityInsteadOfGuessing() {
        assertThat(ProductScope.detectProducts("Spring Batch with Db2"))
                .containsExactly("spring-batch", "db2");
    }

    @Test
    void detectionIsCaseInsensitive() {
        assertThat(ProductScope.detectProducts("SPRING BOOT actuator endpoints"))
                .containsExactly("spring-boot");
        assertThat(ProductScope.detectProducts("cobol copybook records"))
                .containsExactly("cobol");
    }

    @Test
    void recognizesTheZosSpellings() {
        assertThat(ProductScope.detectProducts("z/OS RACF profiles")).containsExactly("zos");
        assertThat(ProductScope.detectProducts("zos system symbols")).containsExactly("zos");
        assertThat(ProductScope.detectProducts("DFHCOMMAREA layout")).containsExactly("cics");
    }

    @Test
    void recognizesTheHlasmProductWithoutScopingGenericAssemblerTalk() {
        assertThat(ProductScope.detectProducts("HLASM USING instruction")).containsExactly("hlasm");
        assertThat(ProductScope.detectProducts("High Level Assembler macro"))
                .containsExactly("hlasm");
        assertThat(ProductScope.detectProducts("high-level assembler DSECT"))
                .containsExactly("hlasm");
        // The generic word "assembler" is not the product: assembler services
        // questions stay under product=zos and must not trigger a mismatch.
        assertThat(ProductScope.detectProducts("assembler services OPEN macro")).isEmpty();
        assertThat(ProductScope.detectProducts("How does the assembler work?")).isEmpty();
    }

    @Test
    void doesNotMatchProductNamesInsideOtherWords() {
        assertThat(ProductScope.detectProducts("mydb2thing")).isEmpty();
    }

    @Test
    void recognizesHomeAssistantSpellings() {
        assertThat(ProductScope.detectProducts("Home Assistant MQTT discovery"))
                .containsExactly("home-assistant");
        assertThat(ProductScope.detectProducts("home-assistant automation setup"))
                .containsExactly("home-assistant");
        assertThat(ProductScope.detectProducts("Hass.io add-on repository"))
                .containsExactly("home-assistant");
        assertThat(ProductScope.detectProducts("Hassio dashboard card"))
                .containsExactly("home-assistant");
    }

    @Test
    void doesNotScopeUnrelatedWordsToHomeAssistant() {
        // German "Hass" and the English "hash" are not the product, and the
        // bare "hass" alias would wrongly auto-scope such queries.
        assertThat(ProductScope.detectProducts("Hass auf Fehler")).isEmpty();
        assertThat(ProductScope.detectProducts("hash the password")).isEmpty();
    }
}
