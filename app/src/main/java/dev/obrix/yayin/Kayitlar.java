package dev.obrix.yayin;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Kayıtlı kod parçacıkları (ad + tür + kod). En fazla 30 kayıt tutulur. */
public final class Kayitlar {

    private static final String ANAHTAR = "kayitlar";
    private static final int AZAMI = 30;

    public static final class Kayit {
        public final String ad;
        public final String tur;
        public final String kod;

        Kayit(String ad, String tur, String kod) {
            this.ad = ad;
            this.tur = tur;
            this.kod = kod;
        }
    }

    private Kayitlar() {
    }

    private static SharedPreferences tercih(Context c) {
        return c.getSharedPreferences("ayarlar", Context.MODE_PRIVATE);
    }

    public static List<Kayit> hepsi(Context c) {
        List<Kayit> liste = new ArrayList<>();
        try {
            JSONArray dizi = new JSONArray(tercih(c).getString(ANAHTAR, "[]"));
            for (int i = 0; i < dizi.length(); i++) {
                JSONObject o = dizi.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                liste.add(new Kayit(o.optString("ad", "isimsiz"),
                        o.optString("tur", "oto"), o.optString("kod", "")));
            }
        } catch (Throwable yoksay) {
            // bozuk kayıt: boş liste
        }
        return liste;
    }

    /** Aynı ad varsa üzerine yazar; en yeni başa gelir. */
    public static void kaydet(Context c, String ad, String tur, String kod) {
        if (ad == null || ad.trim().isEmpty()) {
            ad = "isimsiz";
        }
        if (kod == null || kod.trim().isEmpty()) {
            return;
        }
        List<Kayit> liste = hepsi(c);
        final String hedef = ad.trim();
        liste.removeIf(k -> k.ad.equals(hedef));
        liste.add(0, new Kayit(hedef, tur, kod));
        while (liste.size() > AZAMI) {
            liste.remove(liste.size() - 1);
        }
        yaz(c, liste);
    }

    public static void sil(Context c, String ad) {
        List<Kayit> liste = hepsi(c);
        liste.removeIf(k -> k.ad.equals(ad));
        yaz(c, liste);
    }

    public static void temizle(Context c) {
        yaz(c, new ArrayList<>());
    }

    private static void yaz(Context c, List<Kayit> liste) {
        JSONArray dizi = new JSONArray();
        for (Kayit k : liste) {
            try {
                JSONObject o = new JSONObject();
                o.put("ad", k.ad);
                o.put("tur", k.tur);
                o.put("kod", k.kod);
                dizi.put(o);
            } catch (Throwable yoksay) {
                // atla
            }
        }
        tercih(c).edit().putString(ANAHTAR, dizi.toString()).apply();
    }
}
