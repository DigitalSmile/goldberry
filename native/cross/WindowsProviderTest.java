package dev.goldberry.prototype;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.security.Security;
import java.util.List;

/// Exercises the provider overlay in a separate JVM without installing a Windows JDK.
final class WindowsProviderTest {
    public static void main(String[] args) throws Exception {
        var work = Path.of(args[0]);
        var overlay = work.resolve("test providers.properties");
        if (args.length == 2) {
            WindowsHostBuilderTest.checkProviders(overlay);
            if (Security.getProviders().length != 2 || !"SunRsaSign".equals(Security.getProviders()[1].getName())) {
                throw new AssertionError("A provider from the longer host list survived");
            }
            SecureRandom.getInstanceStrong().nextLong();
            return;
        }

        var policy = work.resolve("java.security");
        for (var invalid : List.of("", "security.provider.1=SunMSCAPI",
                "security.provider.1=SUN\nsecurity.provider.3=SunRsaSign")) {
            Files.writeString(policy, invalid);
            try {
                WindowsHostBuilder.writeProviders(policy, overlay);
                throw new AssertionError("Accepted invalid provider list");
            } catch (IOException expected) {
                if (Files.exists(overlay)) throw new AssertionError("Partial provider file", expected);
            }
        }
        Files.writeString(policy, """
                security.provider.2=SunRsaSign
                security.provider.1=SUN
                securerandom.strongAlgorithms=TargetOnly
                unrelated.setting=TargetOnly
                """);
        WindowsHostBuilder.writeProviders(policy, overlay);
        if (!Files.readAllLines(overlay).equals(List.of(
                "security.provider.1=SUN", "security.provider.2=SunRsaSign", "security.provider.3="))) {
            throw new AssertionError("Expected only the target provider order and a terminating slot");
        }
    }
}
