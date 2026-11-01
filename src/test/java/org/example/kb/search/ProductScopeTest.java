package org.example.kb.search;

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
    void doesNotMatchProductNamesInsideOtherWords() {
        assertThat(ProductScope.detectProducts("mydb2thing")).isEmpty();
    }
}
