# Ahead-of-time binding

## Widget catalogues

A package-private markup widget can share its package with the generated
catalogue. A factory in a different package must be public so the catalogue
can call it. Weaving checks this before registering the generated catalogue.
