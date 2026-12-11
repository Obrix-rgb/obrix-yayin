package dev.obrix.yayin;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Yerel ağ IPv4 adresi (aynı Wi-Fi'daki cihazların kullanacağı adres). */
public final class YerelAg {

    private YerelAg() {
    }

    @SuppressWarnings("deprecation")
    public static String ipv4(Context c) {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                String ad = ni.getName();
                if (!(ad.startsWith("wlan") || ad.startsWith("ap") || ad.startsWith("eth")
                        || ad.startsWith("swlan") || ad.startsWith("rndis"))) {
                    continue;
                }
                for (InetAddress i : Collections.list(ni.getInetAddresses())) {
                    if (i instanceof Inet4Address && !i.isLoopbackAddress()) {
                        return i.getHostAddress();
                    }
                }
            }
        } catch (Throwable yoksay) {
            // ağ arayüzü okunamadı
        }
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                int ip = wm.getConnectionInfo().getIpAddress();
                if (ip != 0) {
                    return String.format("%d.%d.%d.%d", ip & 0xff, (ip >> 8) & 0xff,
                            (ip >> 16) & 0xff, (ip >> 24) & 0xff);
                }
            }
        } catch (Throwable yoksay) {
            // izin yok
        }
        return "";
    }
}
