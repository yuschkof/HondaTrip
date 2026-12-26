import java.security.*;
import java.util.*;
import java.io.*;

class WrapHondaKey {
    static void upload(String name, byte[] data) throws Exception {
        var pb = new ProcessBuilder("gh","secret","set",name,"--repo","yuschkof/HondaTrip","--env","production");
        pb.environment().remove("GH_DEBUG");
        pb.environment().put("GH_HOST","github.com");
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        var p = pb.start();
        try (var out = p.getOutputStream()) { out.write(data); }
        if (p.waitFor()!=0) throw new IOException("Failed: "+name);
    }
    public static void main(String[] args) throws Exception {
        char[] d = "android".toCharArray();
        var local=KeyStore.getInstance(new File(args[0]),d);
        var key=(KeyStore.PrivateKeyEntry)local.getEntry("androiddebugkey",new KeyStore.PasswordProtection(d));
        var digest=MessageDigest.getInstance("SHA-256").digest(key.getCertificate().getEncoded());
        if(!HexFormat.of().formatHex(digest).equals(java.nio.file.Files.readString(java.nio.file.Path.of(args[1])).trim())) throw new SecurityException();
        var pw=Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32));
        var copy=KeyStore.getInstance("PKCS12");
        copy.load(null,null);
        copy.setEntry("hondatrip",key,new KeyStore.PasswordProtection(pw.toCharArray()));
        var out=new ByteArrayOutputStream();
        copy.store(out,pw.toCharArray());
        var check=KeyStore.getInstance("PKCS12");
        check.load(new ByteArrayInputStream(out.toByteArray()),pw.toCharArray());
        if(!check.getKey("hondatrip",pw.toCharArray()).equals(key.getPrivateKey())) throw new SecurityException();
        upload("HONDATRIP_KEYSTORE_B64",Base64.getEncoder().encode(out.toByteArray()));
        upload("HONDATRIP_STORE_PASSWORD",pw.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }
}
