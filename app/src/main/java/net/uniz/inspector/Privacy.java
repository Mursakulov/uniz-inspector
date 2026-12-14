package net.uniz.inspector;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hides only truly private identifiers in anything that leaves the app (screen, clipboard, share, file):
 * VIN, SIM ICCID / IMSI, TUID, last GPS coordinates and Bluetooth/Wi-Fi MAC addresses.
 * File names, folder names and app lists are NOT touched on purpose.
 */
final class Privacy {
    static final String MASK = "<скрыто: личный идентификатор>";

    private static final Pattern MAC = Pattern.compile("(?i)(?<![0-9a-f])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![0-9a-f])");
    private static final Pattern VIN = Pattern.compile(
            "\\b(?=[A-HJ-NPR-Z0-9]*[A-HJ-NPR-Z])(?=[A-HJ-NPR-Z0-9]*\\d)[A-HJ-NPR-Z0-9]{17}\\b");
    private static final Pattern ICCID = Pattern.compile("\\b89\\d{17,18}\\b");
    /** Keys whose VALUE is private. Checked on the part of a line before the first '='. */
    private static final Pattern KEY = Pattern.compile(
            "(?i)(iccid|imsi|tuid|(^|[^a-z0-9])vin($|[^a-z0-9])|last_?lat|last_?lng|last_?lon|_lat($|[^a-z])|_lng($|[^a-z])"
                    + "|_lon($|[^a-z])|latitude|longitude|gps_?(lat|lon|lng|pos))");

    private Privacy() {
    }

    /** Number of values hidden by the last call (for the footer line). */
    static volatile int lastHidden;

    static String scrub(String text) {
        if (text == null) return "";
        int hidden = 0;
        StringBuilder out = new StringBuilder(text.length());
        int pos = 0;
        int n = text.length();
        while (pos <= n) {
            int nl = text.indexOf('\n', pos);
            String line = nl < 0 ? text.substring(pos) : text.substring(pos, nl);
            String res = line;
            int eq = line.indexOf('=');
            if (eq > 0 && KEY.matcher(line.substring(0, eq)).find()) {
                String val = line.substring(eq + 1).trim();
                if (!val.isEmpty() && !val.equals(MASK)) {
                    res = line.substring(0, eq + 1) + " " + MASK;
                    hidden++;
                }
            }
            Matcher m = MAC.matcher(res);
            if (m.find()) {
                res = m.replaceAll("xx:xx:xx:xx:xx:xx");
                hidden++;
            }
            m = VIN.matcher(res);
            if (m.find()) {
                res = m.replaceAll("<VIN скрыт>");
                hidden++;
            }
            m = ICCID.matcher(res);
            if (m.find()) {
                res = m.replaceAll("<ICCID скрыт>");
                hidden++;
            }
            out.append(res);
            if (nl < 0) break;
            out.append('\n');
            pos = nl + 1;
        }
        lastHidden = hidden;
        if (hidden > 0) {
            out.append("\n(Скрыто личных значений: ").append(hidden)
                    .append(". Скрываются только VIN, ICCID/IMSI, TUID, координаты GPS и MAC-адреса.)\n");
        }
        return out.toString();
    }
}
