# Ahead-of-time binding

## Adding it to a build

The weaver ships in `dev.goldberry:goldberry-gradle-plugin`. It rewrites
directories of compiled classes in place. Use `--catalog` to collect widgets,
`--models` to bind models or omit both flags to run both steps.

After removing a binding or changing a bound field's type, an incremental
build may report that a class still calls a generated setter such as
`goldberry$set$count`. Recompile the named calling class against the updated
model, then rerun the weaver. A clean build of the affected module also
recompiles the caller.

After upgrading the plugin, recompile previously woven models to pick up
the new setter code. Use matching versions of the plugin and core library.
Each new setter reports the value, restyle and repaint options together,
so a listener that changes the model cannot reverse the order of updates.

### Gradle

Apply `dev.goldberry.application` in each project that declares widgets
or models. Use Gradle 9.1.0 or newer with a JDK 25 or newer daemon and a
JDK 25 toolchain. The plugin runs the catalogue tasks during `classes`
and `testClasses`. For a native executable, it weaves the models into a
private copy of the application JAR. To publish a library with woven
models, follow [library setup](goldberry-gradle-plugin.md#use-weaving-in-a-library).

### Maven

Run Maven on JDK 25. Set `goldberry.version` to the toolkit release.
Add the weaver to `exec-maven-plugin` so it stays off the application's
runtime classpath. Include the plugin dependencies when invoking
`WeaverMain` in the `process-classes` phase.

```xml
<plugin>
  <groupId>org.codehaus.mojo</groupId>
  <artifactId>exec-maven-plugin</artifactId>
  <version>3.5.0</version>
  <executions>
    <execution>
      <id>weave</id>
      <phase>process-classes</phase>
      <goals><goal>java</goal></goals>
      <configuration>
        <mainClass>dev.goldberry.weaver.WeaverMain</mainClass>
        <includePluginDependencies>true</includePluginDependencies>
        <classpathScope>compile</classpathScope>
        <arguments>
          <argument>${project.build.outputDirectory}</argument>
        </arguments>
      </configuration>
    </execution>
  </executions>
  <dependencies>
    <dependency>
      <groupId>dev.goldberry</groupId>
      <artifactId>goldberry-gradle-plugin</artifactId>
      <version>${goldberry.version}</version>
    </dependency>
  </dependencies>
</plugin>
```

### Any other build

Set `tool` to the path of the downloaded `goldberry-gradle-plugin-<version>.jar`.
Run it with JDK 25. The main class is the weaver. A catalogue-only build
can use the JAR directly.

```sh
java -jar "$tool" --catalog target/classes
```

For model weaving, include the classes and their compile classpath so the
weaver can resolve types when rebuilding stack-map frames. Set
`compileClasspath` to the dependencies used by the Java compiler, including
`goldberry-core`. On Windows use semicolons between classpath entries.

```sh
java -cp "$tool:target/classes:$compileClasspath" \
    dev.goldberry.weaver.WeaverMain target/classes
```

## Widget catalogues

A package-private markup widget can share its package with the generated
catalogue. A factory in a different package must be public so the catalogue
can call it. Weaving checks this before registering the generated catalogue.
Put `@Markup` and its public static `inflate` method on a class. The weaver
rejects an annotated interface even if it declares that method.

## What it refuses

The model inheritance check follows every superclass in the compilation
directory. If both a base class and a subclass are models, an unannotated
class between them still leaves two listener stores. Keep the bound state
in one model or hold a reference to the other model.
