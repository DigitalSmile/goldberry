package example;

/// A native run must reach the image, even when a JVM is on PATH.
public final class Main {
    public static void main(String[] args) {
        if (!"runtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode"))) {
            throw new IllegalStateException("Expected a Native Image executable");
        }
        System.out.println("Native application on JDK " + Runtime.version().feature());
    }
}
