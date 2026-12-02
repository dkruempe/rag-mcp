package io.github.dkruempe.kb.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UrlRedactionTest {

    @Test
    void dropsUserInfoQueryAndFragmentFromHttpUrls() {
        assertThat(UrlRedaction.safe(
                "https://user:secret@example.com/org/repo.git?token=abc#main"))
                .isEqualTo("https://example.com/org/repo.git");
    }

    @Test
    void dropsUserInfoQueryAndFragmentFromSshUrls() {
        assertThat(UrlRedaction.safe("ssh://user:token@host.example/repo.git?token=abc#frag"))
                .isEqualTo("ssh://host.example/repo.git");
    }

    @Test
    void keepsPortAndPathForSchemeUrls() {
        assertThat(UrlRedaction.safe("git://user@host.example:9418/repo.git?x=1"))
                .isEqualTo("git://host.example:9418/repo.git");
    }

    @Test
    void keepsFileUrlsUnchanged() {
        assertThat(UrlRedaction.safe("file:///docs/repo"))
                .isEqualTo("file:///docs/repo");
    }

    @Test
    void dropsUserFromScpLikeRemotes() {
        assertThat(UrlRedaction.safe("git@github.com:org/repo.git"))
                .isEqualTo("github.com:org/repo.git");
        assertThat(UrlRedaction.safe("user:pass@host.example:path/to/repo"))
                .isEqualTo("host.example:path/to/repo");
    }

    @Test
    void keepsLocalPathsUnchanged() {
        assertThat(UrlRedaction.safe("/local/repo")).isEqualTo("/local/repo");
        assertThat(UrlRedaction.safe("./data/repo")).isEqualTo("./data/repo");
        assertThat(UrlRedaction.safe("../repo")).isEqualTo("../repo");
        assertThat(UrlRedaction.safe("C:\\docs\\repo")).isEqualTo("C:\\docs\\repo");
        assertThat(UrlRedaction.safe("C:/docs/repo")).isEqualTo("C:/docs/repo");
    }

    @Test
    void stripsUserInfoAndQueryConservativelyWhenTheUrlDoesNotParse() {
        assertThat(UrlRedaction.safe(
                "https://user:secret@host.example:bad port/repo?token=abc#frag"))
                .isEqualTo("https://host.example:bad port/repo");
        assertThat(UrlRedaction.safe(
                "https://user:p@ss@host.example:bad port/repo?token=abc#frag"))
                .isEqualTo("https://host.example:bad port/repo");
    }

    @Test
    void stripsUserInfoAndQueryFromScpLikeOutputWithoutAScheme() {
        assertThat(UrlRedaction.safe("git@github.com:org/repo.git?token=abc#main"))
                .isEqualTo("github.com:org/repo.git");
        assertThat(UrlRedaction.safe("token@host.example/repo?x=1"))
                .isEqualTo("host.example/repo");
        assertThat(UrlRedaction.safe("host.example/repo@files"))
                .isEqualTo("host.example/repo@files");
    }

    @Test
    void splitsUserInfoAtTheLastAtBeforeTheFirstPathDelimiter() {
        assertThat(UrlRedaction.safe("user:p@ss@host.example:path/to/repo"))
                .isEqualTo("host.example:path/to/repo");
        assertThat(UrlRedaction.safe("user:p@ss@host.example:path?sig=abc#main"))
                .isEqualTo("host.example:path");
    }

    @Test
    void stripsQueryAndFragmentFromUnschemedNonLocalValues() {
        assertThat(UrlRedaction.safe("host.example/repo?token=abc#main"))
                .isEqualTo("host.example/repo");
        assertThat(UrlRedaction.safe("docs/page.html?utm=x"))
                .isEqualTo("docs/page.html");
    }

    @Test
    void keepsLocalPathsWithQueryAndFragmentUnchanged() {
        assertThat(UrlRedaction.safe("/local/repo?token=abc#main"))
                .isEqualTo("/local/repo?token=abc#main");
        assertThat(UrlRedaction.safe("./data/repo?token=abc"))
                .isEqualTo("./data/repo?token=abc");
    }

    @Test
    void reportsHostlessHttpSshAndGitUrisAsInvalid() {
        assertThat(UrlRedaction.safe("https:///etc/passwd")).isEqualTo("<invalid-url>");
        assertThat(UrlRedaction.safe("http://?token=secret")).isEqualTo("<invalid-url>");
        assertThat(UrlRedaction.safe("ssh://user:token@/repo")).isEqualTo("<invalid-url>");
        assertThat(UrlRedaction.safe("git:///repo.git")).isEqualTo("<invalid-url>");
    }

    @Test
    void keepsUnschemedNonRemoteStringsUnchanged() {
        assertThat(UrlRedaction.safe("not a url")).isEqualTo("not a url");
        assertThat(UrlRedaction.safe("README.md")).isEqualTo("README.md");
    }

    @Test
    void keepsNullAndBlankUnchanged() {
        assertThat(UrlRedaction.safe(null)).isNull();
        assertThat(UrlRedaction.safe("")).isEmpty();
        assertThat(UrlRedaction.safe("   ")).isEqualTo("   ");
    }
}
