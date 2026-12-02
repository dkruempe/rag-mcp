package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TechnicalPhraseExtractorTest {

    @Test
    void extractsLockTablePhrase() {
        assertThat(TechnicalPhraseExtractor.extract("How do I lock a table explicitly?"))
                .containsExactly("lock table");
    }

    @Test
    void extractsExecCicsLinkPhrase() {
        assertThat(TechnicalPhraseExtractor.extract("How does EXEC CICS LINK work?"))
                .containsExactly("exec cics", "cics link", "exec cics link");
    }

    @Test
    void splitsSlashIdentifiersIntoSeparateTokens() {
        assertThat(TechnicalPhraseExtractor.extract("What is a z/OS program object?"))
                .containsExactly("z os", "os program", "program object",
                        "z os program", "os program object");
    }

    @Test
    void dropsGermanQuestionWordsButKeepsContentAndIdentifiers() {
        assertThat(TechnicalPhraseExtractor.extract("Wie lautet SQLCODE -803?"))
                .containsExactly("lautet sqlcode", "sqlcode 803", "lautet sqlcode 803");
        assertThat(TechnicalPhraseExtractor.contentTokens(
                "Wie übergebe ich Daten mit einer COMMAREA zwischen CICS-Programmen?"))
                .containsExactly("übergebe", "daten", "commarea", "cics", "programmen");
        // English/IBM homographs must survive the German stopword list.
        assertThat(TechnicalPhraseExtractor.contentTokens("WAS man page and WAR file"))
                .containsExactly("was", "man", "page", "war", "file");
    }

    @Test
    void normalizesFullWidthIdentifiersBeforePhrasing() {
        assertThat(TechnicalPhraseExtractor.extract("ＳＱＬＣＯＤＥ　−８０３"))
                .containsExactly("sqlcode 803");
    }

    @Test
    void skipsSingleTokenQueries() {
        assertThat(TechnicalPhraseExtractor.extract("DFHCOMMAREA")).isEmpty();
        assertThat(TechnicalPhraseExtractor.extract("How do I lock?")).isEmpty();
        assertThat(TechnicalPhraseExtractor.extract(null)).isEmpty();
    }
}
