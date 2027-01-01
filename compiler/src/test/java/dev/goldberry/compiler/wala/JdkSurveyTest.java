package dev.goldberry.compiler.wala;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ibm.wala.ipa.callgraph.AnalysisCacheImpl;

class JdkSurveyTest {
    static class Sample {
        static native int value(int x);

        static int run(int x, int y) {
            return ("result " + value(x) + value(y)).length();
        }
    }

    @Test
    void preservesRepeatedNativeSitesAndSeparatesBootstrapCalls() throws Exception {
        var classes = Path.of(Sample.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var graph = WalaMain.graph(classes, null, Sample.class.getName() + ".run(II)I");
        var method = graph.getEntrypointNodes().iterator().next().getMethod();
        var calls = JdkSurvey.inspect(method, new AnalysisCacheImpl());
        var value = Sample.class.getName() + ".value(I)I";
        assertEquals(4, calls.sites());
        assertEquals(List.of(value, value), calls.nativeDeclarations());
        assertEquals(List.of("java/lang/invoke/StringConcatFactory"), calls.bootstraps());
    }
}
