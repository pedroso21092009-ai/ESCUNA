package com.xyron.game.launcher.auth;

import java.util.GregorianCalendar;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lê datas ISO-8601 do backend (ex.: 2026-12-20T18:30:00.000Z) sem usar APIs novas do Android
 * (SimpleDateFormat "XXX" só existe a partir da API 24; o launcher tem minSdk 21).
 */
public final class IsoTime {

    private static final Pattern PATTERN = Pattern.compile(
            "^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?"
                    + "(Z|[+-]\\d{2}(?::?\\d{2})?)?$");

    private IsoTime() {
    }

    /**
     * @return milissegundos desde 1970 (UTC), ou 0 se o texto for vazio ou inválido.
     * Sem fuso no texto, assume UTC.
     */
    public static long parse(String text) {
        if (text == null) {
            return 0L;
        }
        Matcher m = PATTERN.matcher(text.trim());
        if (!m.matches()) {
            return 0L;
        }
        try {
            GregorianCalendar cal = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
            cal.clear();
            cal.setLenient(false);
            cal.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1,
                    Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)),
                    Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
            long millis = cal.getTimeInMillis();

            String fraction = m.group(7);
            if (fraction != null) {
                String three = (fraction + "00").substring(0, 3);
                millis += Integer.parseInt(three);
            }

            String zone = m.group(8);
            if (zone != null && !"Z".equals(zone)) {
                int sign = zone.charAt(0) == '-' ? -1 : 1;
                String digits = zone.substring(1).replace(":", "");
                int hours = Integer.parseInt(digits.substring(0, 2));
                int minutes = digits.length() >= 4 ? Integer.parseInt(digits.substring(2, 4)) : 0;
                millis -= sign * (hours * 60L + minutes) * 60_000L;
            }
            return millis;
        } catch (IllegalArgumentException e) {
            // Data impossível (ex.: mês 13) com calendário não tolerante.
            return 0L;
        }
    }
}
