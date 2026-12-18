package com.dan.studio;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Alle Prüfläufe von Phase 1 bis 10 nacheinander, jeder in einem eigenen Java, wie mit Umschalt+F6 einzeln; am Ende eine
 * Übersicht. In NetBeans mit Umschalt+F6, Dauer rund sechs Minuten. Für den Teil mit Oracle fragt {@code Phase9Check} nach
 * dem Passwort, wenn {@code GTS_ORACLE_PASSWORT} nicht gesetzt ist.
 */
final class Gesamtpruefung {

    private static final String[] CHECKS = {
        "com.dan.geotiff.Phase1Check", "com.dan.crs.Phase2Check", "com.dan.f3dterrain.Phase3Check", "com.dan.studio.Phase4Check",
        "com.dan.studio.Phase5Check", "com.dan.studio.Phase6Check", "com.dan.studio.Phase7Check", "com.dan.studio.Phase8Check",
        "com.dan.studio.Phase9Check", "com.dan.studio.Phase10Check",
    };
    private static final Pattern RESULT = Pattern.compile("(\\d+) bestanden, (\\d+) fehlgeschlagen");

    private Gesamtpruefung() { }

    public static void main(String[] args) throws Exception {
        long start = System.nanoTime();
        String java = ProcessHandle.current().info().command().orElse("java");
        List<String> rows = new ArrayList<>();
        int passed = 0;
        int failed = 0;
        boolean all = true;
        for (String check : CHECKS) {
            String name = check.substring(check.lastIndexOf('.') + 1);
            System.out.println("\n================ " + name + " ================");
            long t = System.nanoTime();
            Process p = new ProcessBuilder(java, "-XX:+UseSerialGC", "-Xms128m", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-cp",
                    System.getProperty("java.class.path"), check).redirectErrorStream(true).start();
            String last = "";
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = in.readLine()) != null;) {
                    System.out.println(line);
                    if (RESULT.matcher(line).find()) {
                        last = line;
                    }
                }
            }
            int code = p.waitFor();
            double seconds = (System.nanoTime() - t) / 1e9;
            Matcher m = RESULT.matcher(last);
            boolean counted = m.find();
            int ok = counted ? Integer.parseInt(m.group(1)) : 0;
            int bad = counted ? Integer.parseInt(m.group(2)) : 0;
            boolean good = code == 0 && !last.isEmpty() && bad == 0;
            all &= good;
            passed += ok;
            failed += bad;
            rows.add(String.format(Locale.GERMANY, "  %-6s  %-13s %5d bestanden  %3d fehlgeschlagen  %7.1f s", good ? "ok" : "FEHLER", name, ok, bad, seconds));
        }
        System.out.println("\n================ Übersicht ================");
        rows.forEach(System.out::println);
        System.out.printf(Locale.GERMANY, "%n%d bestanden, %d fehlgeschlagen in %d Prüfläufen (%.1f min)%n", passed, failed, CHECKS.length,
                (System.nanoTime() - start) / 60e9);
        System.exit(all ? 0 : 1);
    }
}
