package dev.goldberry.compiler.wala;

import static com.ibm.wala.ipa.callgraph.impl.Everywhere.EVERYWHERE;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.ibm.wala.analysis.typeInference.TypeInference;
import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.classLoader.JavaLanguage;
import com.ibm.wala.ipa.callgraph.AnalysisCacheImpl;
import com.ibm.wala.ipa.callgraph.AnalysisOptions;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.impl.AbstractRootMethod;
import com.ibm.wala.ipa.callgraph.impl.DefaultEntrypoint;
import com.ibm.wala.ipa.callgraph.impl.ExplicitCallGraph;
import com.ibm.wala.ipa.callgraph.propagation.cfa.ContextInsensitiveSSAInterpreter;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAInvokeDynamicInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.CancelException;
import com.ibm.wala.util.graph.Acyclic;

import dev.goldberry.compiler.wala.foreign.ForeignBindings;

/// Follows Java calls and active uses separately. Native declarations are leaves
/// and the runtime supplies the bodies of library instance methods.
final class ProgramGraph {
    private final IClassHierarchy hierarchy;
    private final AnalysisCacheImpl cache = new AnalysisCacheImpl();
    private final ExplicitCallGraph graph;
    private final Set<IClass> classes = new HashSet<>();
    private final Set<CGNode> nodes = new LinkedHashSet<>();
    private final ArrayDeque<CGNode> pending = new ArrayDeque<>();

    ProgramGraph(IClassHierarchy hierarchy) throws CancelException {
        this.hierarchy = hierarchy;
        var options = new AnalysisOptions();
        graph = new ExplicitCallGraph(JavaLanguage.get().getFakeRootMethod(hierarchy, cache), options, cache);
        graph.setInterpreter(new ContextInsensitiveSSAInterpreter(options, cache));
        graph.init();
    }

    private void root(CGNode root, CGNode target) {
        var call = new DefaultEntrypoint(target.getMethod(), hierarchy).addCall((AbstractRootMethod) root.getMethod());
        root.addTarget(call.getCallSite(), target);
    }

    Program discover(IMethod method) throws CancelException {
        var foreign = new ForeignBindings();
        var entry = body(method);
        graph.registerEntrypoint(entry);
        root(graph.getFakeRootNode(), entry);
        while (!pending.isEmpty()) {
            var node = pending.remove();
            foreign.analyze(node, cache);
            if (node.getMethod().isStatic()) require(node.getMethod().getDeclaringClass());
            TypeInference types = null;
            for (var op : node.getIR().getInstructions()) {
                var binding = foreign.site(node, op);
                if (binding != null) {
                    if (binding.initialize() != null) require(binding.initialize());
                    continue;
                }
                if (op instanceof SSAInvokeInstruction call && !(op instanceof SSAInvokeDynamicInstruction)) {
                    if (call.isDispatch()) {
                        // Class is final. Its inherited Object methods cannot reach application overrides.
                        var owner = call.getDeclaredTarget().getDeclaringClass();
                        if (owner.getName().equals(TypeReference.JavaLangObject.getName())) {
                            if (types == null) types = TypeInference.make(node.getIR(), false);
                            if (types.getType(call.getReceiver()).getTypeReference() == TypeReference.JavaLangClass) continue;
                        }
                        for (var target : hierarchy.getPossibleTargets(call.getDeclaredTarget()))
                            connect(node, call, target);
                    } else {
                        var target = hierarchy.resolveMethod(call.getDeclaredTarget());
                        if (target != null) connect(node, call, target);
                    }
                } else if (op instanceof SSAFieldAccessInstruction access && access.isStatic()) {
                    var field = hierarchy.resolveField(access.getDeclaredField());
                    if (field != null && Program.primitiveMirror(access, field) == null)
                        require(field.getDeclaringClass());
                } else if (op instanceof SSANewInstruction allocation && allocation.getConcreteType().isClassType()) {
                    var allocated = hierarchy.lookupClass(allocation.getConcreteType());
                    if (allocated != null) require(allocated);
                }
            }
        }
        for (var root : nodes) {
            if ((root == entry || root.getMethod().isClinit()) && !Acyclic.isAcyclic(graph, root))
                throw new IllegalArgumentException("Recursive calls in " + root.getMethod().getSignature());
        }
        return new Program(graph, entry, List.copyOf(nodes), foreign);
    }

    private void connect(CGNode caller, SSAInvokeInstruction call, IMethod target) throws CancelException {
        if (target.isAbstract() || target.isStatic() != call.isStatic()) return;
        if (!Program.application(target.getDeclaringClass())) {
            if (!call.isStatic()) return;
            // Stop at library factories until their object results have a supported layout.
            if (!target.isNative() && target.getReturnType().isClassType()) return;
        }
        boolean intrinsic = Program.floatingIntrinsic(target);
        if (intrinsic) require(target.getDeclaringClass());
        var callee = target.isNative() || intrinsic ? graph.findOrCreateNode(target, EVERYWHERE) : body(target);
        caller.addTarget(call.getCallSite(), callee);
    }

    private CGNode body(IMethod method) throws CancelException {
        if (method.isNative() || method.isAbstract())
            throw new IllegalArgumentException("Expected Java body for " + method.getSignature());
        var node = graph.findOrCreateNode(method, EVERYWHERE);
        if (nodes.add(node)) pending.add(node);
        return node;
    }

    private void require(IClass type) throws CancelException {
        if (!classes.add(type) || Program.runtimeThrowable(type)) return;
        for (var parent : Program.parents(type)) require(parent);
        var initializer = type.getClassInitializer();
        if (initializer != null) root(graph.getFakeWorldClinitNode(), body(initializer));
    }
}
