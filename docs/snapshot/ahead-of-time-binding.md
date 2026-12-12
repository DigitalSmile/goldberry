# Ahead-of-time binding

## Adding it to a build

After removing a binding or changing a bound field's type, an incremental
build may report that a class still calls a generated setter such as
`goldberry$set$count`. Recompile the named calling class against the updated
model, then rerun the weaver. A clean build of the affected module also
recompiles the caller.

After upgrading the weaver, recompile previously woven models to pick up
the new setter code. Use matching versions of the weaver and core library.
Each new setter reports the value, restyle and repaint options together,
so a listener that changes the model cannot reverse the order of updates.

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
