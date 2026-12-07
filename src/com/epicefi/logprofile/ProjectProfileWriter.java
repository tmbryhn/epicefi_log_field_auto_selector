package com.epicefi.logprofile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Updates only the disabledLogFields.<profile> line in a TunerStudio project.properties.
 * Everything else in the file is kept byte-for-byte. A timestamped backup is written first.
 */
public final class ProjectProfileWriter {
    private ProjectProfileWriter() {
    }

    /** Key as TunerStudio writes it: spaces escaped, e.g. disabledLogFields.TEST\ PROFILE */
    public static String keyFor(String profile) {
        return "disabledLogFields." + profile.replace(" ", "\\ ");
    }

    /** TunerStudio stores ':' escaped inside the value, e.g. Accel\: Lateral. */
    public static String valueFor(List<String> labels) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < labels.size(); i++) {
            if (i > 0) sb.append('|');
            sb.append(labels.get(i).replace(":", "\\:"));
        }
        return sb.toString();
    }

    /** Value of selectedDatalogProfiles, or "" if absent. */
    public static String selectedProfile(Path properties) throws IOException {
        for (String line : read(properties).split("\n", -1)) {
            String l = stripCr(line);
            if (l.startsWith("selectedDatalogProfiles=")) {
                return l.substring("selectedDatalogProfiles=".length()).trim();
            }
        }
        return "";
    }

    /** Available datalog profiles from datalogProfiles= (pipe-separated). */
    public static List<String> profiles(Path properties) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String line : read(properties).split("\n", -1)) {
            String l = stripCr(line);
            if (l.startsWith("datalogProfiles=")) {
                String raw = l.substring("datalogProfiles=".length());
                for (String p : raw.split("\\|", -1)) {
                    String name = p.trim();
                    if (!name.isEmpty() && !out.contains(name)) {
                        out.add(name);
                    }
                }
                break;
            }
        }
        return out;
    }

    /** Name of the file the apply script reads. Line 1: profile name. Line 2: exclusion value. */
    public static final String PENDING_FILE = "pending_log_exclusions.txt";

    /** Ensure at least one datalog profile exists; creates and selects defaultName when missing. */
    public static String ensureDefaultProfile(Path properties, String defaultName) throws IOException {
        List<String> existing = profiles(properties);
        if (!existing.isEmpty()) {
            String selected = selectedProfile(properties);
            if (selected.isEmpty() || !existing.contains(selected)) {
                setSelectedProfile(properties, existing.get(0));
                return existing.get(0);
            }
            return selected;
        }
        List<String> created = new ArrayList<String>();
        created.add(defaultName);
        writeProfiles(properties, created, defaultName);
        return defaultName;
    }

    public static void addProfile(Path properties, String profile) throws IOException {
        String name = profile == null ? "" : profile.trim();
        if (name.isEmpty()) return;
        List<String> existing = profiles(properties);
        if (!existing.contains(name)) {
            existing.add(name);
        }
        writeProfiles(properties, existing, name);
    }

    public static void deleteProfile(Path properties, String profile) throws IOException {
        String name = profile == null ? "" : profile.trim();
        List<String> existing = profiles(properties);
        existing.remove(name);
        String selected = selectedProfile(properties);
        String newSelected = selected;
        if (name.equals(selected)) {
            newSelected = existing.isEmpty() ? "" : existing.get(0);
        } else if (!existing.contains(selected)) {
            newSelected = existing.isEmpty() ? "" : existing.get(0);
        }
        writeProfiles(properties, existing, newSelected);
    }

    public static void setSelectedProfile(Path properties, String profile) throws IOException {
        List<String> existing = profiles(properties);
        String name = (profile == null) ? "" : profile.trim();
        if (!name.isEmpty() && !existing.contains(name)) {
            existing.add(name);
        }
        writeProfiles(properties, existing, name);
    }

    private static void writeProfiles(Path properties, List<String> profiles, String selected) throws IOException {
        String content = read(properties);
        String eol = content.contains("\r\n") ? "\r\n" : "\n";
        StringBuilder sb = new StringBuilder();
        sb.append("|");
        for (int i = 0; i < profiles.size(); i++) {
            if (i > 0) sb.append("|");
            sb.append(profiles.get(i));
        }
        if (!profiles.isEmpty()) sb.append("|");
        String profilesLine = "datalogProfiles=" + sb.toString();
        String selectedLine = "selectedDatalogProfiles=" + (selected == null ? "" : selected);

        List<String> out = new ArrayList<String>();
        boolean replacedProfiles = false;
        boolean replacedSelected = false;
        for (String line : content.split("\n", -1)) {
            String plain = stripCr(line);
            if (plain.startsWith("datalogProfiles=")) {
                if (!replacedProfiles) {
                    out.add(profilesLine);
                    replacedProfiles = true;
                }
                continue;
            }
            if (plain.startsWith("selectedDatalogProfiles=")) {
                if (!replacedSelected) {
                    out.add(selectedLine);
                    replacedSelected = true;
                }
                continue;
            }
            out.add(plain);
        }
        if (!replacedProfiles) out.add(profilesLine);
        if (!replacedSelected) out.add(selectedLine);

        StringBuilder res = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) res.append(eol);
            res.append(out.get(i));
        }
        String result = res.toString();
        if (content.endsWith("\n") && !result.endsWith("\n")) {
            result = result + eol;
        }
        Files.write(properties, result.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** Saves the list for apply_log_profile.bat to write on the next start (TunerStudio must be closed). */
    public static Path writePending(Path projectCfgDir, String profile, List<String> labels) throws IOException {
        Path pending = projectCfgDir.resolve(PENDING_FILE);
        String text = profile + "\n" + valueFor(labels) + "\n";
        Files.write(pending, text.getBytes(StandardCharsets.ISO_8859_1));
        return pending;
    }

    /** Returns the backup path. */
    public static Path write(Path properties, String profile, List<String> labels) throws IOException {
        String content = read(properties);
        String eol = content.contains("\r\n") ? "\r\n" : "\n";
        String key = keyFor(profile);
        String newLine = key + "=" + valueFor(labels);

        Path backup = properties.resolveSibling(properties.getFileName()
                + ".bak-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()));
        Files.copy(properties, backup, StandardCopyOption.REPLACE_EXISTING);

        List<String> out = new ArrayList<>();
        boolean replaced = false;
        for (String line : content.split("\n", -1)) {
            String plain = stripCr(line);
            if (plain.startsWith(key + "=")) {
                if (!replaced) {
                    out.add(newLine);
                    replaced = true;
                }
                continue;
            }
            out.add(plain);
        }
        if (!replaced) {
            // keep a trailing empty element from a final newline in place
            int at = out.size();
            if (at > 0 && out.get(at - 1).isEmpty()) {
                out.add(at - 1, newLine);
            } else {
                out.add(newLine);
            }
        }
        String result = String.join(eol, out);

        Path tmp = properties.resolveSibling(properties.getFileName() + ".tmp");
        Files.write(tmp, result.getBytes(StandardCharsets.ISO_8859_1));
        Files.move(tmp, properties, StandardCopyOption.REPLACE_EXISTING);
        return backup;
    }

    private static String read(Path properties) throws IOException {
        return new String(Files.readAllBytes(properties), StandardCharsets.ISO_8859_1);
    }

    private static String stripCr(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }
}
