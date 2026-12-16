package example;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ImageTest {
    @Test
    void runsOnTheJvmAndInTheImage() {
        assertEquals(25, Runtime.version().feature());
        if (System.getProperty("org.graalvm.nativeimage.imagecode") != null) {
            Main.main(new String[0]);
        }
    }
}
