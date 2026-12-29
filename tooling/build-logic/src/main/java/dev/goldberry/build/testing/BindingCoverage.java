package dev.goldberry.build.testing;

import org.jacoco.core.analysis.Analyzer;
import org.jacoco.core.analysis.CoverageBuilder;
import org.jacoco.core.analysis.IClassCoverage;
import org.jacoco.core.analysis.IMethodCoverage;
import org.jacoco.core.internal.analysis.ClassCoverageImpl;
import org.jacoco.core.internal.analysis.MethodCoverageImpl;
import org.jacoco.core.tools.ExecFileLoader;
import org.jacoco.report.DirectorySourceFileLocator;
import org.jacoco.report.FileMultiReportOutput;
import org.jacoco.report.MultiReportVisitor;
import org.jacoco.report.MultiSourceFileLocator;
import org.jacoco.report.html.HTMLFormatter;
import org.jacoco.report.xml.XMLFormatter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;

/// One JaCoCo report for the Java libraries, application plugin and Showcase.
/// Generated native bindings have their own layout and ABI checks.
public final class BindingCoverage {
    public static final List<String> PROJECTS = List.of(
            ":common", ":core", ":widgets", ":native:gradle-plugin", ":example",
            ":optional:camera", ":optional:emoji", ":optional:gpu", ":optional:html",
            ":optional:math", ":optional:media", ":optional:mic", ":optional:plot",
            ":optional:spell", ":optional:vector");

    private BindingCoverage() {}

    /// Combine every suite's probes before analyzing either version of a class.
    public static void write(List<File> roots, List<String> modes, File output) throws IOException {
        var data = new ExecFileLoader();
        var sources = new MultiSourceFileLocator(4);
        for (var root : roots) {
            sources.add(new DirectorySourceFileLocator(new File(root, "src/main/java"), "UTF-8", 4));
            for (var mode : modes) {
                var probes = new File(root, "build/jacoco/test-" + mode + ".exec");
                var before = data.getSessionInfoStore().getInfos().size();
                data.load(probes);
                if (data.getSessionInfoStore().getInfos().size() == before) {
                    throw new IOException("No test session in " + probes);
                }
            }
        }

        var coverage = new CoverageBuilder();
        for (var root : roots) {
            var classes = new LinkedHashMap<String, IClassCoverage>();
            var analyzer = new Analyzer(data.getExecutionDataStore(),
                    type -> classes.merge(type.getName(), type, BindingCoverage::merge));
            for (var mode : modes) {
                var snapshot = new File(root, "build/jacoco/" + mode);
                if (analyzer.analyzeAll(snapshot) == 0) {
                    throw new IOException("No tested classes in " + snapshot);
                }
            }
            classes.values().forEach(coverage::visitCoverage);
        }

        Files.createDirectories(output.toPath());
        try (var xml = Files.newOutputStream(output.toPath().resolve("testCodeCoverageReport.xml"))) {
            var report = new MultiReportVisitor(List.of(
                    new XMLFormatter().createVisitor(xml),
                    new HTMLFormatter().createVisitor(new FileMultiReportOutput(new File(output, "html")))));
            report.visitInfo(data.getSessionInfoStore().getInfos(), data.getExecutionDataStore().getContents());
            report.visitBundle(coverage.getBundle("Goldberry"), sources);
            report.visitEnd();
        }
    }

    // Equal ids already share probes. Rewritten methods have different probe numbers.
    private static IClassCoverage merge(IClassCoverage first, IClassCoverage second) {
        if (first.getId() == second.getId()) {
            return first;
        }
        var merged = new ClassCoverageImpl(first.getName(), first.getId(), false);
        merged.setSourceFileName(first.getSourceFileName());
        merged.setSuperName(first.getSuperName());
        merged.setInterfaces(first.getInterfaceNames());
        merged.setSignature(first.getSignature());
        var methods = new LinkedHashMap<String, IMethodCoverage>();
        for (var type : List.of(first, second)) {
            for (var method : type.getMethods()) {
                if (method.getFirstLine() >= 0) {
                    methods.merge(method.getName() + method.getDesc(), method, BindingCoverage::mergeLines);
                }
            }
        }
        methods.values().forEach(merged::addMethod);
        return merged;
    }

    // Count each line once. Instruction and branch identities do not survive weaving,
    // so retain the better covered version of each line without adding the two counts.
    private static IMethodCoverage mergeLines(IMethodCoverage first, IMethodCoverage second) {
        var merged = new MethodCoverageImpl(first.getName(), first.getDesc(), first.getSignature());
        boolean usedFirst = false;
        boolean usedSecond = false;
        int last = Math.max(first.getLastLine(), second.getLastLine());
        for (int n = Math.min(first.getFirstLine(), second.getFirstLine()); n <= last; n++) {
            var a = first.getLine(n);
            var b = second.getLine(n);
            if (b.getInstructionCounter().getTotalCount() > 0
                    && (a.getInstructionCounter().getTotalCount() == 0
                    || b.getInstructionCounter().getCoveredRatio() > a.getInstructionCounter().getCoveredRatio())) {
                usedSecond = true;
                merged.increment(b.getInstructionCounter(), b.getBranchCounter(), n);
            } else if (a.getInstructionCounter().getTotalCount() > 0) {
                usedFirst = true;
                merged.increment(a.getInstructionCounter(), a.getBranchCounter(), n);
            }
        }
        // Only bytecode can distinguish multiple decisions on one source line.
        if (!usedFirst || !usedSecond) {
            return usedSecond ? second : first;
        }
        merged.incrementMethodCounter();
        return merged;
    }
}
