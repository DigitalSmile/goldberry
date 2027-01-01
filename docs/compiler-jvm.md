# JVM coverage behind the Java to LLVM comparison

[Findings and estimates](compiler-semantics.md) ·
[Implementation IDs](compiler-changes.md) ·
[Verification](verification.md#semantic-inventory)

The classifications describe the `ba85e1e29` baseline. Later checks cover
[static initialization, arrays and generated roots](verification.md#qr-and-managed-arrays),
[narrow primitive values](verification.md#narrow-primitive-values)
and [floating-point operations](verification.md#floating-point-values).

## All JVM instructions

The [JVMS opcode table](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-7.html)
defines 202 instruction bytes from 00 through C9. The
[JDK 25 class-file API](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/classfile/Opcode.html)
exposes 201 regular names and 12 widened forms in place of the single
`wide` prefix. The map below collapses those forms. The suffix in
`goto_w`, `jsr_w` and `ldc_w` belongs to a separate opcode.

| Classification | Bytes | Meaning after WALA |
|---|---:|---|
| SSA | 61 | Local, stack, no-op or encoding detail. The resulting values still need types and liveness. |
| Current | 54 | The integer emitter has the primary operation. This is a code review classification, without a per-opcode execution claim. |
| Partial | 10 | Some operands, signatures or failure paths still need work. |
| Add | 74 | The primary operation is missing. |
| Legacy | 3 | `jsr`, `ret` and `jsr_w` are forbidden in class-file version 51 and later and outside the compiler target. |

Thus 199 defined bytes remain legal in version 69, including the prefix.
[JVMS §4.9.1](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-4.html#jvms-4.9.1)
and [§6.2](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-6.html#jvms-6.2)
also exclude CA (`breakpoint`), FE and FF (`impdep1`, `impdep2`) and
the 51 unassigned bytes CB–FD from ordinary class files. Reject these
before emission. Each byte counts once regardless of implementation cost.

Read across to find the primary checklist IDs. Shared rules such as
effect order, precise exceptions, GC and synchronization apply wherever
observable. The [instruction definitions](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-6.html#jvms-6.5)
determine these interactions. Do not decode opcodes again in the emitter.

| Hex | JVM mnemonics | Class | Meaning | IDs |
|---|---|---|---|---|
| 0x00 | `nop` | SSA | No computation | F04 |
| 0x01 | `aconst_null` | Add | Null reference | A02 |
| 0x02–0a, 10–11 | `iconst_m1 iconst_0 iconst_1 iconst_2 iconst_3 iconst_4 iconst_5 lconst_0 lconst_1 bipush sipush` | Current | Immediate integer constants | N01 |
| 0x0b–0f | `fconst_0 fconst_1 fconst_2 dconst_0 dconst_1` | Add | Floating constants | N09 |
| 0x12–14 | `ldc ldc_w ldc2_w` | Partial | By pool tag, including references and dynamic constants | W02 N01 N09 Y01 Y02 Y03 Y05 |
| 0x15–19 | `iload lload fload dload aload` | SSA | Local inputs | W02 |
| 0x1a–21 | `iload_0 iload_1 iload_2 iload_3 lload_0 lload_1 lload_2 lload_3` | SSA | Short-form local inputs | W02 |
| 0x22–29 | `fload_0 fload_1 fload_2 fload_3 dload_0 dload_1 dload_2 dload_3` | SSA | Short-form floating inputs | W02 |
| 0x2a–2d | `aload_0 aload_1 aload_2 aload_3` | SSA | Short-form reference inputs | W02 |
| 0x2e–31, 33–35 | `iaload laload faload daload baload caload saload` | Add | Checked primitive reads | A10 A11 |
| 0x32 | `aaload` | Add | Checked reference read | A10 A12 |
| 0x36–3a | `istore lstore fstore dstore astore` | SSA | New definitions | W02 |
| 0x3b–42 | `istore_0 istore_1 istore_2 istore_3 lstore_0 lstore_1 lstore_2 lstore_3` | SSA | Short-form local definitions | W02 |
| 0x43–4a | `fstore_0 fstore_1 fstore_2 fstore_3 dstore_0 dstore_1 dstore_2 dstore_3` | SSA | Short-form floating definitions | W02 |
| 0x4b–4e | `astore_0 astore_1 astore_2 astore_3` | SSA | Short-form reference definitions | W02 |
| 0x4f–52, 54–56 | `iastore lastore fastore dastore bastore castore sastore` | Add | Checked primitive writes | A10 A11 |
| 0x53 | `aastore` | Add | Checked component type and traced store | A10 A12 |
| 0x57–5f | `pop pop2 dup dup_x1 dup_x2 dup2 dup2_x1 dup2_x2 swap` | SSA | Stack shape becomes uses and aliases. Preserve producer effects. | F05 W07 |
| 0x60–61, 64–65, 68–69, 74–75 | `iadd ladd isub lsub imul lmul ineg lneg` | Current | Integer arithmetic | N02 |
| 0x62–63, 66–67, 6a–6b, 76–77 | `fadd dadd fsub dsub fmul dmul fneg dneg` | Add | Floating arithmetic | N09 N10 |
| 0x6c–6d, 70–71 | `idiv ldiv irem lrem` | Partial | Scalar arithmetic works. Managed failure needs a handler. | N05 N06 D08 |
| 0x6e–6f, 72–73 | `fdiv ddiv frem drem` | Add | Floating quotient and remainder | N11 |
| 0x78–7d | `ishl lshl ishr lshr iushr lushr` | Current | Masked shifts | N04 |
| 0x7e–83 | `iand land ior lor ixor lxor` | Current | Integer bit operations | N03 |
| 0x84 | `iinc` | Current | SSA integer addition | N02 |
| 0x85, 88, 91–93 | `i2l l2i i2b i2c i2s` | Current | Integral casts | N07 |
| 0x86–87, 89–8a, 8d, 90 | `i2f i2d l2f l2d f2d d2f` | Add | Floating results | N13 |
| 0x8b–8c, 8e–8f | `f2i f2l d2i d2l` | Add | Saturating casts | N14 |
| 0x94 | `lcmp` | Current | Signed comparison | N03 |
| 0x95–98 | `fcmpl fcmpg dcmpl dcmpg` | Add | Unordered comparison | N12 |
| 0x99–9e | `ifeq ifne iflt ifge ifgt ifle` | Current | Integer test against zero | W03 |
| 0x9f–a4 | `if_icmpeq if_icmpne if_icmplt if_icmpge if_icmpgt if_icmple` | Current | Integer pair comparison | N03 W03 |
| 0xa5–a6, c6–c7 | `if_acmpeq if_acmpne ifnull ifnonnull` | Add | Reference and null branches | A02 |
| 0xa7, c8 | `goto goto_w` | Current | Normal successor | W03 |
| 0xa8–a9, c9 | `jsr ret jsr_w` | Legacy | Older class files only | F06 |
| 0xaa–ab | `tableswitch lookupswitch` | Current | Integer switches | W04 |
| 0xac–ad | `ireturn lreturn` | Partial | Integer result. Narrow and synchronized returns need more. | N08 D12 D13 |
| 0xae–b1 | `freturn dreturn areturn return` | Add | Floating, reference and void results | D01 D12 D13 |
| 0xb2–b3 | `getstatic putstatic` | Add | Static storage and class initialization | A03 L05 L09 |
| 0xb4–b5 | `getfield putfield` | Add | Instance storage | A04 L05 |
| 0xb6 | `invokevirtual` | Add | Virtual and signature-polymorphic calls | D04 D06 |
| 0xb7 | `invokespecial` | Add | Special selection and construction | D03 A06 |
| 0xb8 | `invokestatic` | Partial | Static calls within the scalar subset | D02 |
| 0xb9 | `invokeinterface` | Add | Interface selection | D05 |
| 0xba | `invokedynamic` | Add | Dynamic linkage | D06 Y06 Y07 |
| 0xbb | `new` | Add | Class allocation | A05 L09 |
| 0xbc–bd | `newarray anewarray` | Add | One dimension | A08 |
| 0xbe | `arraylength` | Add | Null check and length | A10 |
| 0xbf | `athrow` | Add | Throw and unwind | D09 D10 |
| 0xc0–c1 | `checkcast instanceof` | Add | Runtime type checks | A07 L03 |
| 0xc2–c3 | `monitorenter monitorexit` | Add | Monitor acquisition and release | M09 T03 |
| 0xc4 | `wide` | SSA | Operand width prefix | F04 |
| 0xc5 | `multianewarray` | Add | Multiple dimensions | A09 |

## Constants and attributes

[JVMS §4.4](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-4.html#jvms-4.4)
defines 17 constant pool tags. Names below follow
[PoolEntry](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/classfile/constantpool/PoolEntry.html)
without the `TAG_` prefix. Pool entries can require resolution even when
the instruction family already has an LLVM implementation.

| Pool tags | Java meaning | IDs |
|---|---|---|
| `UTF8 NAME_AND_TYPE` | Modified UTF-8, member names and descriptors | F03 W02 |
| `INTEGER LONG FLOAT DOUBLE` | Exact primitive values and category widths | N01 N09 |
| `CLASS STRING` | Class resolution and interned strings | L04 Y01 Y02 |
| `FIELDREF METHODREF INTERFACE_METHODREF` | Symbolic resolution, access and invocation | L05 L06 L07 |
| `METHOD_TYPE METHOD_HANDLE` | Caller-specific lookup and types | Y03 Y04 |
| `DYNAMIC INVOKE_DYNAMIC` | Dynamically computed constant or call site | Y05 Y06 |
| `MODULE PACKAGE` | Named module graph and packages | L02 |

[JVMS §4.7](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-4.html#jvms-4.7)
defines 30 attributes. Their presence, location and version rules belong
to the reader. Their effects can reach the runtime even when WALA emits
no separate operation. The last row identifies the additional names in
[JDK 25 Attributes](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/classfile/Attributes.html).

| Attributes | Use | IDs |
|---|---|---|
| `Code StackMapTable` | Bodies, protected ranges and verifier input | F04 F05 D10 |
| `ConstantValue` | Class initialization | L08 |
| `BootstrapMethods` | Dynamic linkage | Y05 Y06 |
| `NestHost NestMembers PermittedSubclasses` | Access and hierarchy restrictions | L03 L07 |
| `Exceptions InnerClasses EnclosingMethod Synthetic Signature Record` | Binary and reflective metadata. Checked exception declarations are separate from the handler table. | F07 Y09 |
| `SourceFile LineNumberTable LocalVariableTable LocalVariableTypeTable` | Source locations and optional debug information | W09 H09 |
| `SourceDebugExtension Deprecated MethodParameters` | Tooling and parameter metadata | F07 Y09 |
| `RuntimeVisibleAnnotations RuntimeInvisibleAnnotations AnnotationDefault` | Annotations, visibility and defaults | F07 Y09 |
| `RuntimeVisibleParameterAnnotations RuntimeInvisibleParameterAnnotations` | Parameter annotations | F07 Y09 |
| `RuntimeVisibleTypeAnnotations RuntimeInvisibleTypeAnnotations` | Type-use annotations | F07 Y09 |
| `Module ModulePackages ModuleMainClass` | Module descriptor, packages and entry | L02 T09 |
| `CharacterRangeTable CompilationID ModuleHashes ModuleResolution ModuleTarget SourceID` | Six JDK extensions, outside the 30. Retain only as required by the image or tools. | F07 |

## WALA visitor coverage

Of 23 [SSA visitor families](../compiler/src/test/java/dev/goldberry/compiler/wala/SemanticInventoryTest.java),
10 have a path in [the emitter](../compiler/src/main/java/dev/goldberry/compiler/llvm/WalaLlvm.java),
12 need executable behavior and one is an optional analysis fact.
A single `visitInvoke` covers both static helpers and dynamic sites.
Loaders, constants, target effects and method flags still require review.

### Existing paths

| WALA visitor | Working today | Remaining obligation | IDs |
|---|---|---|---|
| `visitGoto` | Branch via the normal successor, including fall-through. | Keep the actual predecessor when checks or cleanup split an edge. | W03 |
| `visitConditionalBranch` | Integer equality and signed ordering, taken and fall-through paths. | Reference identity and null tests. Preserve short-circuit effects. | W03 A02 |
| `visitSwitch` | Integer keys, shared labels and default. | Exercise joins after guarded calls. Object and pattern switches also need their linkage code. | W04 |
| `visitPhi` | Integer joins and loop back edges in WALA predecessor order. | Merge typed references and floating values. Account for exceptional predecessors and root each live input on its own edge. | W05 |
| `visitUnaryOp` | Wrapping integer negation. | Floating negation including signed zero. Distinguish any Pi refinement before treating a unary value as negation. | N02 N09 W06 |
| `visitBinaryOp` | Wrapping int/long arithmetic, bit operations, masked shifts, division and remainder including minimum divided by −1. | Floating arithmetic and remainder. Route integer zero divisors to Java handlers in managed code. | N02 N04 N05 N06 N10 N11 |
| `visitComparison` | Long comparison yields −1, 0 or 1. | Float and double comparisons with the correct unordered result for each of `cmpl` and `cmpg`. | N03 N12 |
| `visitConversion` | Int/long conversion and narrowing to byte, short or char. | Float/double conversions, rounding, NaN to zero, saturation, then any narrower integer conversion. | N07 N13 N14 |
| `visitInvoke` | One resolved accessible static application target, acyclic calls and integer results. | Void, reference and other primitive signatures, receiver dispatch, recursion, JDK targets, dynamic linkage, native effects and exceptional results. | D01–D07 Y03–Y08 |
| `visitReturn` | Check integer width, write the result on success and return status 0. | Void without an operand, narrow and reference results, ownership transfer and cleanup on every exit. | D12 D13 |

### Additional paths

| WALA visitor | Use | Java behavior to preserve | IDs |
|---|---|---|---|
| `visitGet` | Fields | Resolve the actual field owner. Trigger static initialization when required. For instances check the receiver and read the inherited slot with the right width and memory ordering. | A03 A04 |
| `visitPut` | Fields | Apply static initialization or receiver checks, final-field restrictions, narrowing, reference tracking and volatile publication. | A03 A04 |
| `visitNew` | Objects and arrays | Distinguish arrays from instances. Validate dimensions and size, zero storage, preserve fresh identity and allocation failure. Initialize a class before allocating its instances. | A05 A08 A09 |
| `visitArrayLoad` | Arrays | Check null then bounds. Load with the right sign or zero extension, element width and reference lifetime. | A10–A12 |
| `visitArrayStore` | Arrays | Check null, bounds, then reference compatibility. Narrow primitive stores and update traced slots for references. No write on failure. | A10–A12 |
| `visitArrayLength` | General arrays | Check null and return the immutable Java int length. | A10 |
| `visitCheckCast` | Objects | Null passes. Check class, interface and array assignability, preserve identity or throw `ClassCastException`. | A07 |
| `visitInstanceof` | Objects | Null is false. Use the same assignability rules as casts and reference stores. | A07 |
| `visitLoadMetadata` | Class literals | Resolve class mirrors, method types and handles. Preserve identity and access checks. A class literal alone does not run the initializer. | Y01 Y03 |
| `visitThrow` | Exceptions | Throw the original object, convert a null throw to `NullPointerException`, search handlers or propagate. | D08–D10 |
| `visitGetCaughtException` | Exceptions | Supply the selected handler with the rooted throwable and the locals visible at the throw site. | D09 D10 |
| `visitMonitor` | Shared heap | Enter and exit the object's reentrant monitor. Check null and ownership, preserve ordering and release on the specified paths. | M09 T03 |
| `visitPi` | Optional analysis | A successor-specific refinement of an existing value. Leave disabled or reuse the value on that edge. It adds no runtime operation. | W06 |

`SSAInvokeDynamicInstruction` is an invoke subclass. Parameters, constants,
implicit exceptions, synchronized method flags and class initialization
are outside this visitor count. WALA's Java factory does not produce the
address-of and indirect load/store operations used by other languages.

## Java SE modules

This is the complete reference census. The [compiler target](compiler-plan.md#target-boundary)
excludes desktop and legacy compatibility. The [service priorities](compiler-reuse.md#which-services-to-implement-first)
use `java.base` callers only.

I scanned the Linux x64 Temurin 25.0.5.1+2 image with the JDK class-file
API. The [java.se module](https://docs.oracle.com/en/java/javase/25/docs/api/java.se/module-summary.html)
requires these 20 modules. Counts include non-public implementation
classes and constructors. They exclude `module-info.class`, the
aggregator itself and all `jdk.*` providers. **Bodies** means methods
with a Code attribute. **Native owners** counts classes declaring at
least one native method. [Reproduction](verification.md#semantic-inventory)

| Module | Class files | Methods | Bodies | Native | Native owners | Primary work |
|---|---:|---:|---:|---:|---:|---|
| [java.base](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/module-summary.html) | 7,428 | 66,629 | 61,930 | 700 | 106 | P01–P11, L, H, Y, T |
| [java.compiler](https://docs.oracle.com/en/java/javase/25/docs/api/java.compiler/module-summary.html) | 156 | 773 | 494 | 0 | 0 | P15 |
| [java.datatransfer](https://docs.oracle.com/en/java/javase/25/docs/api/java.datatransfer/module-summary.html) | 24 | 216 | 200 | 0 | 0 | P12 |
| [java.desktop](https://docs.oracle.com/en/java/javase/25/docs/api/java.desktop/module-summary.html) | 5,375 | 50,926 | 47,331 | 608 | 138 | P12 |
| [java.instrument](https://docs.oracle.com/en/java/javase/25/docs/api/java.instrument/module-summary.html) | 10 | 94 | 64 | 13 | 1 | P14 |
| [java.logging](https://docs.oracle.com/en/java/javase/25/docs/api/java.logging/module-summary.html) | 54 | 472 | 462 | 0 | 0 | P13 |
| [java.management](https://docs.oracle.com/en/java/javase/25/docs/api/java.management/module-summary.html) | 428 | 3,830 | 3,134 | 67 | 8 | P13 |
| [java.management.rmi](https://docs.oracle.com/en/java/javase/25/docs/api/java.management.rmi/module-summary.html) | 23 | 271 | 234 | 0 | 0 | P11 P13 |
| [java.naming](https://docs.oracle.com/en/java/javase/25/docs/api/java.naming/module-summary.html) | 246 | 2,340 | 2,102 | 0 | 0 | P11 |
| [java.net.http](https://docs.oracle.com/en/java/javase/25/docs/api/java.net.http/module-summary.html) | 352 | 3,274 | 3,046 | 0 | 0 | P09 |
| [java.prefs](https://docs.oracle.com/en/java/javase/25/docs/api/java.prefs/module-summary.html) | 25 | 208 | 156 | 3 | 1 | P13 |
| [java.rmi](https://docs.oracle.com/en/java/javase/25/docs/api/java.rmi/module-summary.html) | 136 | 786 | 716 | 1 | 1 | P11 |
| [java.scripting](https://docs.oracle.com/en/java/javase/25/docs/api/java.scripting/module-summary.html) | 17 | 166 | 112 | 0 | 0 | P15 |
| [java.security.jgss](https://docs.oracle.com/en/java/javase/25/docs/api/java.security.jgss/module-summary.html) | 236 | 2,525 | 2,290 | 33 | 4 | P10 |
| [java.security.sasl](https://docs.oracle.com/en/java/javase/25/docs/api/java.security.sasl/module-summary.html) | 34 | 262 | 240 | 0 | 0 | P10 |
| [java.sql](https://docs.oracle.com/en/java/javase/25/docs/api/java.sql/module-summary.html) | 76 | 1,290 | 315 | 0 | 0 | P16 |
| [java.sql.rowset](https://docs.oracle.com/en/java/javase/25/docs/api/java.sql.rowset/module-summary.html) | 53 | 1,742 | 1,628 | 0 | 0 | P16 |
| [java.transaction.xa](https://docs.oracle.com/en/java/javase/25/docs/api/java.transaction.xa/module-summary.html) | 3 | 16 | 3 | 0 | 0 | P16 |
| [java.xml](https://docs.oracle.com/en/java/javase/25/docs/api/java.xml/module-summary.html) | 2,209 | 22,384 | 20,225 | 0 | 0 | P17 |
| [java.xml.crypto](https://docs.oracle.com/en/java/javase/25/docs/api/java.xml.crypto/module-summary.html) | 400 | 2,765 | 2,586 | 0 | 0 | P10 P17 |
| **Total (20)** | 17,285 | 160,969 | 147,268 | 1,425 | 259 |  |

Of the 160,969 methods, 147,268 have bytecode, 1,425 are native and
12,276 have no body and no native flag (for example, abstract interface methods).
The presence of bytecode does not guarantee WALA reachability or
successful execution. A module with no native declarations can still
depend on native services in other modules. A single VM primitive may
cover many declarations. Some methods require special treatment despite
having bytecode. These counts therefore remain separate from the
implementation checklist.
