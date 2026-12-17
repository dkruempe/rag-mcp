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

    @Test
    void resolvesCompoundDb2PlatformNamesToTheConcretePlatform() {
        assertThat(ProductScope.detectProducts("How do I lock a table in Db2 for z/OS?"))
                .containsExactly("db2-zos");
        assertThat(ProductScope.detectProducts("Db2 LUW exclusive locking"))
                .containsExactly("db2-luw");
        assertThat(ProductScope.detectProducts("Db2 z/OS vs Db2 LUW locking"))
                .containsExactly("db2-luw", "db2-zos");
        assertThat(ProductScope.detectProducts("Db2 for z/OS JCL batch job"))
                .contains("db2-zos");
    }

    @Test
    void doesNotTreatSharedSqlstateAsAnUnambiguousDb2Signal() {
        assertThat(ProductScope.detectProducts("What does SQLSTATE 23505 mean?"))
                .doesNotContain("db2")
                .doesNotContain("db2-luw")
                .doesNotContain("db2-zos");
        assertThat(ProductScope.detectProducts("Why does SQLCODE -803 occur?"))
                .containsExactly("db2");
    }

    @Test
    void detectsTheOtherIndexedProductsByNameOrStrongTerms() {
        assertThat(ProductScope.detectProducts("PostgreSQL VACUUM dead rows"))
                .containsExactly("postgresql");
        assertThat(ProductScope.detectProducts("How do I tune autovacuum thresholds?"))
                .containsExactly("postgresql");
        assertThat(ProductScope.detectProducts("How does MVCC avoid blocking readers?"))
                .containsExactly("postgresql");
        assertThat(ProductScope.detectProducts("How do I see the execution plan of a query?"))
                .containsExactly("postgresql");
        assertThat(ProductScope.detectProducts("How do I publish a container port?"))
                .containsExactly("docker");
        assertThat(ProductScope.detectProducts(
                "How do I pass configuration to a container with a ConfigMap?"))
                .containsExactly("kubernetes");
        assertThat(ProductScope.detectProducts("Which phases does the Maven build lifecycle have?"))
                .containsExactly("maven");
        assertThat(ProductScope.detectProducts("How do I use the Gradle Wrapper?"))
                .containsExactly("gradle");
        assertThat(ProductScope.detectProducts("Wie schreibe ich Assertions in JUnit?"))
                .containsExactly("junit");
        assertThat(ProductScope.detectProducts("TypeScript union types"))
                .containsExactly("typescript");
        assertThat(ProductScope.detectProducts("How should I name a variable? Clean code basics"))
                .containsExactly("clean-code");
        assertThat(ProductScope.detectProducts(
                "How do I manage the Testcontainers lifecycle with the JUnit extension?"))
                .containsExactly("spring-boot", "junit");
    }

    @Test
    void recognizesTechnicalProductVocabularyWithoutScopingEnglishProse() {
        assertThat(ProductScope.detectProducts(
                "How do I test several conditions in sequence with EVALUATE?"))
                .containsExactly("cobol");
        assertThat(ProductScope.detectProducts(
                "Wie prüfe ich den Inhalt eines Feldes mit INSPECT?"))
                .containsExactly("cobol");
        assertThat(ProductScope.detectProducts(
                "How do I create and apply an LBAC security policy?"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts(
                "How do I open an explicit PL/SQL cursor and fetch rows from it?"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts(
                "What is the message exit in the binder used for?"))
                .containsExactly("zos");
        assertThat(ProductScope.detectProducts(
                "What are data spaces used for in a z/Architecture address space?"))
                .containsExactly("zos");
        assertThat(ProductScope.detectProducts(
                "How do I add a new record to a VSAM file?")).containsExactly("cobol");
        assertThat(ProductScope.detectProducts(
                "How do I capture the access plan chosen for a query with EXPLAIN?"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts("How do I restore a database from an image?"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts("How do I reorganize a table?"))
                .containsExactly("db2");
        // Lower-case English prose must not be misread as a COBOL keyword.
        assertThat(ProductScope.detectProducts("How do I call a service?"))
                .doesNotContain("cobol");
        assertThat(ProductScope.detectProducts("How do I inspect a container?"))
                .doesNotContain("cobol");
    }

    @Test
    void explicitProductNamesTakePrecedenceOverGenericSignalsOfOtherProducts() {
        assertThat(ProductScope.detectProducts("How do I read a Db2 execution plan?"))
                .containsExactly("db2");
        assertThat(ProductScope.detectProducts("Db2 LUW execution plan"))
                .containsExactly("db2-luw");
        assertThat(ProductScope.detectProducts(
                "How do I see the execution plan of a query?"))
                .containsExactly("postgresql");

        // The upper-case COBOL verb signal yields to an explicit product name:
        // ordinary all-caps English words in a Spring Boot question must not
        // turn it into a multi-product COBOL question.
        assertThat(ProductScope.detectProducts(
                "How do I CALL a Spring Boot REST endpoint?"))
                .containsExactly("spring-boot");
        // Limitation: without any product name, an uncontextualized upper-case
        // English verb such as CALL still matches the measured COBOL statement
        // signal (same rule as the EVALUATE/INSPECT baseline cases above).
    }
}
