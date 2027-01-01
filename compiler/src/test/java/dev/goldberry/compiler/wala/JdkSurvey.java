package dev.goldberry.compiler.wala;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ModuleFinder;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.ibm.wala.analysis.typeInference.TypeInference;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.ipa.callgraph.AnalysisScope;
import com.ibm.wala.ipa.callgraph.AnalysisCacheImpl;
import com.ibm.wala.ipa.cha.ClassHierarchyFactory;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.ssa.SSAInvokeDynamicInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.types.Selector;
import com.ibm.wala.types.TypeReference;

/// Audits the build JDK one method at a time, independently of application reachability.
record JdkSurvey(IClassHierarchy hierarchy, BufferedWriter bodies, BufferedWriter natives) {
    record Calls(int sites, List<String> nativeDeclarations, List<String> bootstraps) {}

    static Calls inspect(IMethod method, AnalysisCacheImpl cache) {
        var ir = cache.getIR(method);
        if (ir == null || cache.getDefUse(ir) == null || TypeInference.make(ir, true).extractAllResults() == null)
            throw new IllegalStateException("Incomplete WALA analysis for " + method.getSignature());
        var natives = new ArrayList<String>();
        var bootstraps = new ArrayList<String>();
        int sites = 0;
        for (var operations = ir.iterateAllInstructions(); operations.hasNext();) {
            if (operations.next() instanceof SSAInvokeInstruction call) {
                sites++;
                if (call instanceof SSAInvokeDynamicInstruction dynamic) {
                    bootstraps.add(dynamic.getBootstrap().methodClass());
                } else {
                    // The declaration can differ from the target selected by a receiver.
                    var target = method.getClassHierarchy().resolveMethod(call.getDeclaredTarget());
                    if (target != null && target.isNative()) natives.add(target.getSignature());
                }
            }
        }
        return new Calls(sites, natives, bootstraps);
    }

    private void writeClass(String name, ClassModel model, AnalysisCacheImpl cache) throws IOException {
        var owner = model.thisClass().asInternalName();
        var type = hierarchy.lookupClass(TypeReference.findOrCreate(hierarchy.getScope().getPrimordialLoader(), "L" + owner));
        for (var member : model.methods()) {
            var signature = member.methodName().stringValue() + member.methodType().stringValue();
            var key = name + "\t" + owner + "\t" + signature;
            if (member.flags().has(AccessFlag.NATIVE)) natives.write(key + "\n");
            if (member.code().isEmpty()) continue;
            var method = type == null ? null : type.getMethod(Selector.make(signature));
            if (method == null || !method.getDeclaringClass().equals(type))
                throw new IOException("Missing WALA declaration for " + key);
            var calls = inspect(method, cache);
            bodies.write(key + "\t" + calls.sites() + "\t" + String.join(" ", calls.nativeDeclarations())
                    + "\t" + String.join(" ", calls.bootstraps()) + "\n");
        }
    }

    static void main(String[] args) throws Exception {
        var system = ModuleFinder.ofSystem();
        var modules = system.find("java.se").orElseThrow().descriptor().requires().stream()
                .map(ModuleDescriptor.Requires::name).sorted().toList();
        var scope = AnalysisScope.createJavaAnalysisScope();
        for (var name : modules) scope.addJDKModuleToScope(name);
        var hierarchy = ClassHierarchyFactory.make(scope);
        var parser = ClassFile.of();
        var output = Files.createDirectories(Path.of(args[0]));
        try (var bodies = Files.newBufferedWriter(output.resolve("bodies.tsv"));
             var natives = Files.newBufferedWriter(output.resolve("natives.tsv"))) {
            natives.write("module\towner\tmethod\n");
            bodies.write("module\towner\tmethod\tinvokeSites\tnativeDeclarations\tbootstrapOwners\n");
            var survey = new JdkSurvey(hierarchy, bodies, natives);
            for (var name : modules) {
                var cache = new AnalysisCacheImpl();
                try (var module = system.find(name).orElseThrow().open(); var files = module.list()) {
                    var classes = files.filter(p -> p.endsWith(".class") && !p.equals("module-info.class"));
                    for (var path : classes.sorted().toList()) {
                        try (var stream = module.open(path).orElseThrow()) {
                            survey.writeClass(name, parser.parse(stream.readAllBytes()), cache);
                        }
                    }
                }
            }
        }
    }
}
