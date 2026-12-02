package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KbInstanceLockTest {

    @TempDir
    Path tempDir;

    @Test
    void secondLockAttemptForSameHomeFailsWithClearMessage() throws IOException {
        Path home = Files.createDirectory(tempDir.resolve("home"));

        try (KbInstanceLock first = KbInstanceLock.acquire(home)) {
            assertThat(first.home()).isEqualTo(home);

            assertThatThrownBy(() -> KbInstanceLock.acquire(home))
                    .isInstanceOf(KbInstanceLockException.class)
                    .hasMessageContaining("Another kb instance is running")
                    .hasMessageContaining(home.toString())
                    .hasMessageContaining("KB_HOME");
        }
    }

    @Test
    void differentHomesCanHoldLocksIndependently() throws IOException {
        Path firstHome = Files.createDirectory(tempDir.resolve("first"));
        Path secondHome = Files.createDirectory(tempDir.resolve("second"));

        try (KbInstanceLock first = KbInstanceLock.acquire(firstHome);
                KbInstanceLock second = KbInstanceLock.acquire(secondHome)) {
            assertThat(first.home()).isEqualTo(firstHome);
            assertThat(second.home()).isEqualTo(secondHome);
        }
    }

    @Test
    void lockIsReleasedWhenClosed() throws IOException {
        Path home = Files.createDirectory(tempDir.resolve("reusable"));

        KbInstanceLock.acquire(home).close();

        try (KbInstanceLock again = KbInstanceLock.acquire(home)) {
            assertThat(again.home()).isEqualTo(home);
        }
    }
}
