package com.example.hello;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class CounterSmokeTest {
    @Test
    void rejectsAnUnknownOrWrongDestination() {
        assertThrows(IllegalArgumentException.class, () -> CounterSmoke.checkRuntime("unknown"));
        var wrong = System.getProperty("os.name").startsWith("Windows") ? "linux-x64" : "windows-x64";
        assertThrows(AssertionError.class, () -> CounterSmoke.checkRuntime(wrong));
    }

    @Test
    void preservesUnicodeNamesAndAppendedBytes() throws IOException {
        CounterSmoke.checkFiles();
    }

    @Test
    void exchangesBytesOverLoopbackFromAVirtualThread() throws Exception {
        CounterSmoke.checkLoopback();
    }
}
