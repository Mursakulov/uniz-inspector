package net.uniz.dvrexport;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * Находит локальные IPv4-адреса устройства. Pure Java, без Android-зависимостей.
 * Скопировано без изменений (кроме пакета) из net.phonedrop.receiver.NetUtil — тот же код уже
 * проверен в PhoneDrop на этой же магнитоле/хотспоте.
 */
final class NetUtil {

    static final class Addr {
        final String iface;
        final String ip;
        final int score;

        Addr(String iface, String ip, int score) {
            this.iface = iface;
            this.ip = ip;
            this.score = score;
        }
    }

    private NetUtil() {
    }

    /** Кандидаты адресов, лучший первым. Пусто, если нет пригодной сети. */
    static List<Addr> candidates() {
        List<Addr> out = new ArrayList<Addr>();
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                String n = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.ROOT);
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) {
                        continue;
                    }
                    int score = 0;
                    if (n.startsWith("wlan") || n.startsWith("wifi") || n.startsWith("ap")) {
                        score += 100;
                    } else if (n.startsWith("eth")) {
                        score += 80;
                    }
                    if (a.isSiteLocalAddress()) {
                        score += 50;
                    }
                    if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("tun")
                            || n.startsWith("ppp") || n.startsWith("dummy") || n.startsWith("p2p")) {
                        score -= 100;
                    }
                    out.add(new Addr(ni.getName(), a.getHostAddress(), score));
                }
            }
        } catch (SocketException ignored) {
            // нет сетевых интерфейсов
        }
        Collections.sort(out, new Comparator<Addr>() {
            @Override
            public int compare(Addr x, Addr y) {
                return y.score - x.score;
            }
        });
        return out;
    }
}
