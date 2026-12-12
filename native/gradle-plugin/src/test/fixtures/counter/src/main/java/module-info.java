/// The modular Goldberry counter.
module com.example.hello {
    requires dev.goldberry.core;
    requires dev.goldberry.widgets;

    opens com.example.hello to dev.goldberry.core;
}
