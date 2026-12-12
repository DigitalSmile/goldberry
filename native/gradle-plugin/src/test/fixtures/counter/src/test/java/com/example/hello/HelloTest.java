package com.example.hello;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class HelloTest {

    @Test
    @Timeout(30)
    void rendersTheStylesheetAndRunsTheKdlAction() {
        new Hello().verifyCounter();
    }
}
