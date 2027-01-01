package dev.goldberry.compiler.wala;

import static com.ibm.wala.ipa.callgraph.impl.Everywhere.EVERYWHERE;
import static com.ibm.wala.util.collections.Iterator2Iterable.make;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IField;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.classLoader.ShrikeClass;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.CallGraph;
import com.ibm.wala.ipa.callgraph.Entrypoint;
import com.ibm.wala.ipa.callgraph.cha.CHACallGraph;
import com.ibm.wala.ipa.callgraph.impl.DefaultEntrypoint;
import com.ibm.wala.ssa.SSAFieldAccessInstruction;
import com.ibm.wala.ssa.SSAInvokeInstruction;
import com.ibm.wala.ssa.SSANewInstruction;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.CancelException;
import com.ibm.wala.util.graph.Acyclic;
import com.ibm.wala.util.graph.traverse.DFS;

/// The selected kernel and the application methods needed to execute it.
/// Keep the underlying class files or JAR open through object emission.
///
/// @param graph application call graph, including any extra analysis roots
/// @param entry the resolved method selected by the caller
/// @param nodes reachable methods, including required class initializers and their helpers
public record Program(CallGraph graph, CGNode entry, List<CGNode> nodes) {
    static Program discover(IMethod entry) throws CancelException {
        var hierarchy = entry.getDeclaringClass().getClassHierarchy();
        var roots = new LinkedHashSet<IMethod>();
        roots.add(entry);
        while (true) {
            int before = roots.size();
            var graph = new CHACallGraph(hierarchy, true);
            graph.init(roots.stream().<Entrypoint>map(m -> new DefaultEntrypoint(m, hierarchy)).toList());
            var nodes = new LinkedHashSet<CGNode>();
            var classes = new HashSet<IClass>();
            var pending = new ArrayDeque<IMethod>();
            pending.add(entry);
            while (!pending.isEmpty()) {
                var method = pending.remove();
                var root = graph.getNode(method, EVERYWHERE);
                if (root == null) {
                    // WALA discovers a class through its calls, but a field alone may be its only use.
                    if (!roots.add(method)) throw new IllegalArgumentException("Missing WALA node for " + method);
                    continue;
                }
                if (!Acyclic.isAcyclic(graph, root))
                    throw new IllegalArgumentException("Recursive calls in " + method.getSignature());
                for (var node : make(DFS.iterateDiscoverTime(graph, root))) {
                    if (!nodes.add(node)) continue;
                    if (node.getMethod().isStatic())
                        require(node.getMethod().getDeclaringClass(), classes, pending);
                    var ir = node.getIR();
                    if (ir == null) continue;
                    for (var op : ir.getInstructions()) {
                        if (op instanceof SSAFieldAccessInstruction access && access.isStatic()) {
                            var field = hierarchy.resolveField(access.getDeclaredField());
                            if (field != null) require(field.getDeclaringClass(), classes, pending);
                        } else if (op instanceof SSANewInstruction allocation && allocation.getConcreteType().isClassType()) {
                            var allocated = hierarchy.lookupClass(allocation.getConcreteType());
                            if (allocated != null) require(allocated, classes, pending);
                        }
                    }
                }
            }
            if (roots.size() == before)
                return new Program(graph, graph.getNode(entry, EVERYWHERE), List.copyOf(nodes));
        }
    }

    private static void require(IClass type, Set<IClass> seen, ArrayDeque<IMethod> pending) {
        if (!seen.add(type) || !application(type)) return;
        for (var parent : parents(type)) require(parent, seen, pending);
        var initializer = type.getClassInitializer();
        if (initializer != null) pending.add(initializer);
    }

    /// {@return whether the application supplies this class}
    ///
    /// @param type resolved class
    public static boolean application(IClass type) {
        return type.getClassHierarchy().getScope().isApplicationLoader(type.getClassLoader());
    }

    /// Checks visibility, including reciprocal nest membership for private calls and fields.
    ///
    /// @param owner class declaring the member
    /// @param caller class issuing the access
    /// @param isPublic whether the member is public
    /// @param isPrivate whether the member is private
    /// @return whether the access is supported
    public static boolean accessible(IClass owner, IClass caller, boolean isPublic, boolean isPrivate) {
        if (owner == caller || isPublic && owner.isPublic()) return true;
        if (owner.getClassLoader() != caller.getClassLoader()
                || !Objects.equals(owner.getName().getPackage(), caller.getName().getPackage())) return false;
        if (!isPrivate) return true;
        var host = nest(owner);
        return host != null && host == nest(caller);
    }

    private static IClass nest(IClass type) {
        if (!(type instanceof ShrikeClass klass)) return null;
        var file = ClassFile.of();
        var member = file.parse(klass.getReader().getBytes());
        var declared = member.findAttribute(Attributes.nestHost());
        if (declared.isEmpty()) return type;
        var name = declared.get().nestHost().asInternalName();
        var ref = TypeReference.findOrCreate(type.getClassLoader().getReference(), "L" + name);
        if (!(type.getClassHierarchy().lookupClass(ref) instanceof ShrikeClass host)) return null;
        var model = file.parse(host.getReader().getBytes());
        return model.findAttribute(Attributes.nestMembers()).stream().flatMap(a -> a.nestMembers().stream())
                .anyMatch(entry -> entry.asSymbol().equals(member.thisClass().asSymbol())) ? host : null;
    }

    /// {@return the superclass followed by interfaces declaring concrete instance methods in initialization order}
    /// Active use of an interface initializes only the interface itself.
    ///
    /// @param type class or interface about to be initialized
    public static List<IClass> parents(IClass type) {
        var parents = new LinkedHashSet<IClass>();
        if (type.getSuperclass() != null) parents.add(type.getSuperclass());
        initializedInterfaces(type, parents, new HashSet<>());
        return type.isInterface() ? List.of() : List.copyOf(parents);
    }

    private static void initializedInterfaces(IClass type, Set<IClass> parents, Set<IClass> seen) {
        var interfaces = type.getDirectInterfaces();
        if (type instanceof ShrikeClass owner && interfaces.size() != owner.getReader().getInterfaceCount())
            throw new IllegalArgumentException("Missing superinterface of " + type.getName());
        for (var parent : interfaces) {
            if (!seen.add(parent)) continue;
            initializedInterfaces(parent, parents, seen);
            // The VM includes private instance methods as well as Java default methods.
            if (parent.getDeclaredMethods().stream().anyMatch(m -> !m.isAbstract() && !m.isStatic()))
                parents.add(parent);
        }
    }

    /// {@return the class's own initializer, or null if it declares none}
    ///
    /// @param type class or interface about to be initialized
    public CGNode initializer(IClass type) {
        if (!application(type) && graph.getClassHierarchy().isAssignableFrom(
                graph.getClassHierarchy().lookupClass(TypeReference.JavaLangThrowable), type)) return null;
        var initializer = type.getClassInitializer();
        if (initializer == null) return null;
        var node = graph.getNode(initializer, EVERYWHERE);
        if (node == null) throw new IllegalArgumentException("Unsupported class initialization for " + type.getName());
        return node;
    }

    /// {@return the application declaration of a field, including an inherited field}
    ///
    /// @param access read or write instruction
    public IField field(SSAFieldAccessInstruction access) {
        var field = graph.getClassHierarchy().resolveField(access.getDeclaredField());
        if (field == null || access.isStatic() != field.isStatic() || !application(field.getDeclaringClass()))
            throw new IllegalArgumentException("Unsupported field " + access.getDeclaredField());
        if (!access.isStatic()) return field;
        var symbolic = graph.getClassHierarchy().lookupClass(access.getDeclaredField().getDeclaringClass());
        // WALA can prefer a superclass over a conflicting interface in separately compiled inputs.
        if (symbolic != field.getDeclaringClass() && symbolic.getAllImplementedInterfaces().stream()
                .flatMap(type -> type.getDeclaredStaticFields().stream())
                .anyMatch(other -> other.getDeclaringClass() != field.getDeclaringClass()
                        && other.getName().equals(field.getName())
                        && other.getFieldTypeReference().equals(field.getFieldTypeReference())))
            throw new IllegalArgumentException("Ambiguous inherited field " + access.getDeclaredField());
        return field;
    }

    /// {@return whether the first active use can determine the values observed by later kernel calls}
    public boolean hasInitializationCycle() {
        var checked = new HashSet<IClass>();
        // The entry's initialization always starts before any input-dependent branch.
        checked.add(entry.getMethod().getDeclaringClass());
        for (var node : nodes) {
            if (node.getMethod().isClinit() && cyclic(node.getMethod().getDeclaringClass(), checked, new HashSet<>()))
                return true;
        }
        return false;
    }

    private boolean cyclic(IClass type, Set<IClass> checked, Set<IClass> active) {
        if (checked.contains(type)) return false;
        if (!active.add(type)) return true;
        for (var parent : parents(type)) if (cyclic(parent, checked, active)) return true;
        var initializer = initializer(type);
        if (initializer != null) {
            for (var node : make(DFS.iterateDiscoverTime(graph, initializer))) {
                var owner = node.getMethod().getDeclaringClass();
                if (owner != type && cyclic(owner, checked, active)) return true;
                for (var op : node.getIR().getInstructions()) {
                    if (op instanceof SSAFieldAccessInstruction access && access.isStatic()) {
                        var declaring = field(access).getDeclaringClass();
                        if (declaring != type && cyclic(declaring, checked, active)) return true;
                    }
                }
            }
        }
        active.remove(type);
        checked.add(type);
        return false;
    }

    /// {@return the unique application target of a resolved invocation}
    ///
    /// @param caller method containing the invocation
    /// @param call invocation instruction
    public CGNode target(CGNode caller, SSAInvokeInstruction call) {
        var targets = graph.getPossibleTargets(caller, call.getCallSite());
        var target = targets.size() == 1 ? targets.iterator().next() : null;
        if (target == null || target.getMethod().isStatic() != call.isStatic())
            throw new IllegalArgumentException("Unsupported call " + call.getDeclaredTarget());
        return target;
    }

    /// Reads the declaring class file without executing its initializer.
    ///
    /// @param field resolved application field
    /// @return the int or long `ConstantValue`, if present
    public static OptionalLong constantValue(IField field) {
        var type = field.getFieldTypeReference();
        if (type != TypeReference.Int && type != TypeReference.Long) return OptionalLong.empty();
        if (!(field.getDeclaringClass() instanceof ShrikeClass owner))
            throw new IllegalArgumentException("Missing class file for " + field);
        var model = ClassFile.of().parse(owner.getReader().getBytes());
        for (var member : model.fields()) {
            if (member.fieldName().equalsString(field.getName().toString())
                    && member.fieldType().equalsString(type.getName().toString())) {
                return member.findAttribute(Attributes.constantValue()).stream()
                        .mapToLong(value -> ((Number) value.constant().constantValue()).longValue()).findFirst();
            }
        }
        throw new IllegalArgumentException("Missing field " + field);
    }
}
