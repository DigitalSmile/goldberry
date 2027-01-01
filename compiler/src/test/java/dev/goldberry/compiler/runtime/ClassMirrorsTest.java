package dev.goldberry.compiler.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/// HotSpot reference for the worker sequence in class_mirrors_test.c.
class ClassMirrorsTest {
    @Test
    void resolvesLiteralsAndRuntimeTypesWithoutEarlyInitialization() {
        assertEquals(1, ClassMirrors.run(0, 0));
        assertEquals(1, ClassMirrors.run(1, 0));
        assertEquals(1, ClassMirrors.run(2, 0));
        for (int x = 0; x < 3; x++) assertEquals(1, ClassMirrors.run(3, x));
        assertEquals(1, ClassMirrors.run(4, 0));
        assertEquals(1, ClassMirrors.run(5, 0));
        assertEquals(1, ClassMirrors.run(5, 1));
    }
}
