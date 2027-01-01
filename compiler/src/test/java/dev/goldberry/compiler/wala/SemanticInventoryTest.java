package dev.goldberry.compiler.wala;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.Opcode;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.ibm.wala.ssa.SSAInstruction;

class SemanticInventoryTest {
    private static final Path DOCS = Path.of("..", "docs");

    private static List<String> names(String rowPattern) throws IOException {
        var coverage = Files.readString(DOCS.resolve("compiler-jvm.md"));
        return Pattern.compile(rowPattern, Pattern.MULTILINE).matcher(coverage).results()
                .flatMap(row -> Arrays.stream(row.group(1).split(" "))).sorted().toList();
    }

    @Test
    void listsEveryWalaVisitorFamilyOnce() throws IOException {
        var families = Arrays.stream(SSAInstruction.IVisitor.class.getMethods())
                .map(Method::getName).filter(name -> name.startsWith("visit")).sorted().toList();
        assertEquals(families, names("^\\| `(visit\\w+)` \\|"));
    }

    @Test
    void coversEveryOpcodeIncludingTheWidePrefix() throws IOException {
        var opcodes = Arrays.stream(Opcode.values())
                .map(op -> op.isWide() ? "wide" : op.name().toLowerCase(Locale.ROOT))
                .distinct().sorted().toList();
        assertEquals(opcodes, names("^\\| 0x[^|]+\\| `([^`]+)` \\|"));
    }

    @Test
    void coversPoolTagsAndAttributes() throws ReflectiveOperationException, IOException {
        var tags = Arrays.stream(PoolEntry.class.getFields()).map(field -> field.getName())
                .filter(name -> name.startsWith("TAG_")).map(name -> name.substring(4)).sorted().toList();
        assertEquals(tags, names("^\\| `([A-Z][A-Z0-9_ ]+)` \\|"));
        var attributes = new HashSet<String>();
        for (var field : Attributes.class.getFields()) {
            if (field.getName().startsWith("NAME_")) attributes.add((String) field.get(null));
        }
        assertEquals(attributes.stream().sorted().toList(), names("^\\| `([A-Z][a-z][a-zA-Z ]+)` \\|"));
    }

    @Test
    void classifiesEachOpenItemOnce() throws IOException {
        var changes = Files.readString(DOCS.resolve("compiler-changes.md"));
        var open = Pattern.compile("(?m)^\\| ([A-Z]\\d\\d) \\| (?:Extend|Add)\\b").matcher(changes);
        var reuse = Files.readString(DOCS.resolve("compiler-reuse.md"));
        var rows = Pattern.compile("(?m)^\\| ([A-Z0-9 ]+) \\| (?:Use|Adapt|Own) \\|").matcher(reuse);
        assertEquals(open.results().map(item -> item.group(1)).filter(id -> !id.startsWith("X")).sorted().toList(),
                rows.results().flatMap(row -> Arrays.stream(row.group(1).split(" "))).sorted().toList());
    }

    @Test
    void totalsMatchTheChecklist() throws IOException {
        var report = Files.readString(DOCS.resolve("compiler-semantics.md"));
        var changes = Files.readString(DOCS.resolve("compiler-changes.md"));
        var items = Pattern.compile("(?m)^\\| ([A-Z]\\d\\d) \\| (Keep|Extend|Add)(?: ([SML]))? \\|")
                .matcher(changes).results().toList();
        assertEquals(items.size(), items.stream().map(item -> item.group(1)).distinct().count());
        long minimum = 0, maximum = 0;
        for (var line : report.lines().filter(line -> line.matches("\\| [A-Z] \\| .*")).toList()) {
            var cells = line.substring(2).split(" \\| ");
            var key = cells[0];
            if (cells[1].startsWith("[")) {
                var area = items.stream().filter(item -> item.group(1).startsWith(key)).toList();
                long keep = area.stream().filter(item -> item.group(2).equals("Keep")).count();
                long extend = area.stream().filter(item -> item.group(2).equals("Extend")).count();
                long open = area.size() - keep;
                assertTrue(line.endsWith("| %d | %d | %d | %d |".formatted(keep, extend, open - extend, open)), line);
            } else {
                long count = items.stream().filter(item -> key.equals(item.group(3))).count();
                assertEquals(Long.toString(count), cells[2]);
                var rates = cells[3].split("–");
                minimum += count * Integer.parseInt(rates[0]);
                maximum += count * Integer.parseInt(rates[1]);
            }
        }
        assertTrue(report.contains("**%d–%d**".formatted(minimum, maximum)));
    }
}
