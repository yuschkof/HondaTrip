import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

// Run from the repository root with JDK 21 and Android SDK Build Tools 35.0.0.
class VerifyApk {
    static final Path tools = Path.of(System.getenv("ANDROID_HOME"), "build-tools", "35.0.0");
    static final String exe = File.separatorChar == '\\' ? ".exe" : "";
    static final Set<String> permissions = Set.of(
        "android.permission.BLUETOOTH", "android.permission.BLUETOOTH_CONNECT",
        "android.permission.POST_NOTIFICATIONS", "android.permission.WAKE_LOCK",
        "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
        "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
        "io.hondatrip.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");

    static String run(String... args) throws Exception {
        var p = new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        var output = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IOException(args[0] + " failed\n" + output);
        return output;
    }

    static Map<String,String> entries(String apk) throws Exception {
        var hashes = new HashMap<String,String>();
        try (var zip = new ZipFile(apk)) {
            for (var entry : Collections.list(zip.entries())) {
                var digest = MessageDigest.getInstance("SHA-256");
                try (var in = new DigestInputStream(zip.getInputStream(entry), digest)) {
                    in.transferTo(OutputStream.nullOutputStream());
                }
                if (hashes.put(entry.getName(), HexFormat.of().formatHex(digest.digest())) != null)
                    throw new SecurityException("Duplicate APK entry");
            }
        }
        return hashes;
    }

    // apksigner derives the JAR signature name from the key alias. Only exclude
    // one complete set added by signing, never other META-INF files.
    static void compareContents(Map<String,String> signed, Map<String,String> unsigned) {
        var contents = new HashMap<>(signed);
        var blocks = contents.keySet().stream()
            .filter(name -> name.matches("META-INF/[A-Z0-9_-]{1,8}\\.(RSA|DSA|EC)"))
            .toList();
        if (blocks.size() == 1) {
            String block = blocks.get(0);
            String sf = block.substring(0, block.lastIndexOf('.')) + ".SF";
            var signature = Set.of(block, sf, "META-INF/MANIFEST.MF");
            if (contents.keySet().containsAll(signature) && Collections.disjoint(unsigned.keySet(), signature))
                contents.keySet().removeAll(signature);
        }
        if (!contents.equals(unsigned)) throw new SecurityException("APK entries differ");
        System.out.println("All " + contents.size() + " non-signature entries match");
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2)
            throw new IllegalArgumentException("Usage: VerifyApk.java signed.apk [local-unsigned.apk] | --unsigned local.apk");
        boolean signed = !args[0].equals("--unsigned");
        String apk = signed ? args[0] : args[1];
        String aapt = tools.resolve("aapt"+exe).toString();
        String info = run(aapt,"dump","badging",apk);
        if (!info.startsWith("package: name='io.hondatrip' ") || info.contains("application-debuggable"))
            throw new SecurityException("Wrong package or debuggable APK");
        System.out.println(info.lines().findFirst().orElseThrow());
        var actual = new TreeSet<String>();
        for (String line : run(aapt,"dump","permissions",apk).lines().toList()) {
            if (!line.startsWith("uses-permission")) continue;
            if (!line.startsWith("uses-permission: name='")) throw new SecurityException(line);
            actual.add(line.split("'")[1]);
        }
        var code = java.util.regex.Pattern.compile(" versionCode='([0-9]+)'").matcher(info.lines().findFirst().orElseThrow());
        if (!code.find()) throw new SecurityException("Missing version code");
        var expected = new TreeSet<>(permissions);
        if (Long.parseLong(code.group(1)) >= 8) expected.add("android.permission.INTERNET");
        if (!actual.equals(expected)) throw new SecurityException("Unexpected permission set: " + actual);
        System.out.println("Permission list OK (" + actual.size() + "), INTERNET: " + actual.contains("android.permission.INTERNET"));
        if (!signed) return;

        String cert = Files.readString(Path.of("android/signing.sha256")).trim();
        String report = run(Path.of(System.getProperty("java.home"),"bin","java"+exe).toString(),
            "-jar",tools.resolve("lib/apksigner.jar").toString(),"verify","--print-certs",apk);
        var signers = report.lines().filter(s -> s.matches("Signer #\\d+ certificate SHA-256 digest: .*")).toList();
        if (!cert.matches("[0-9a-f]{64}") || !signers.equals(List.of("Signer #1 certificate SHA-256 digest: "+cert)))
            throw new SecurityException("Signing certificate mismatch");
        System.out.println("Signature OK, certificate SHA-256 " + cert);
        if (args.length == 2) compareContents(entries(apk), entries(args[1]));
    }
}
