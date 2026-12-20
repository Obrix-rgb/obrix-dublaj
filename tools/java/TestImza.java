import dev.obrix.dublaj.Json;
import dev.obrix.dublaj.Kripto;
import java.nio.file.*;
import java.util.*;
import java.security.PublicKey;

public class TestImza {
    static final String ACIK = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEptoHIiAHVHxomdrzeZHtot/bFXp+HaRUahPe632qCtVggEoAj+Moa842bXV0nmrvMovlmLyGqe12Zrv0mccvgQ==";
    static String imzaMetni(Map<String, Object> m) {
        String notlar = Json.al(m, "notlar", "");
        return "DUBLAJ-UPDATE-V1\n" + Json.sayi(m.get("kod"), 0) + "\n" + Json.al(m, "ad", "") + "\n"
                + Json.al(m, "url", "") + "\n" + Json.al(m, "sha256", "") + "\n"
                + (Json.alBool(m, "zorunlu", true) ? "true" : "false") + "\n" + Json.al(m, "yayin", "") + "\n"
                + Kripto.sha256Hex(notlar);
    }
    public static void main(String[] a) throws Exception {
        String s = new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8");
        Map<String, Object> m = Json.nesneOku(s);
        PublicKey k = Kripto.acikAnahtar(ACIK);
        boolean ok = Kripto.dogrula(k, imzaMetni(m), Json.al(m, "imza", ""));
        System.out.println("imza gecerli mi: " + ok + " | kod=" + Json.sayi(m.get("kod"), -1) + " | ad=" + Json.al(m, "ad", ""));
        if (!ok) throw new AssertionError("imza gecersiz");
        // bozulmuş içerik reddedilmeli
        m.put("kod", 99999);
        boolean ok2 = Kripto.dogrula(k, imzaMetni(m), Json.al(m, "imza", ""));
        System.out.println("bozulmus icerik reddedildi mi: " + (!ok2));
        if (ok2) throw new AssertionError("bozuk imza kabul edildi");
    }
}
