package com.epicefi.logprofile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decides which log fields do not apply to the tune. Pure Java, no TunerStudio API. */
public final class ExclusionRules {
    static final String NONE = "NONE";
    static final String INACTIVE = "Inactive";

    /** Tune access as seen through TunerStudio (or a test double). */
    public interface Tune {
        boolean has(String parameter);
        String text(String parameter);
        double number(String parameter);
    }

    /** One line of feature_rules.tsv: fields matching the pattern are excluded when setting == disabledValue. */
    public static final class FeatureRule {
        public final String feature;
        public final String setting;
        public final String disabledValue;
        public final Pattern variables;

        FeatureRule(String feature, String setting, String disabledValue, Pattern variables) {
            this.feature = feature;
            this.setting = setting;
            this.disabledValue = disabledValue;
            this.variables = variables;
        }
    }

    public static final class Result {
        public final int cylinders;
        public final boolean[] camInUse;
        public final boolean acInUse;
        public final int totalFields;
        public final List<String> excludedVars = new ArrayList<>();
        public final List<String> excludedLabels = new ArrayList<>();
        public final List<String> excludedReasons = new ArrayList<>();

        Result(int cylinders, boolean[] camInUse, boolean acInUse, int totalFields) {
            this.cylinders = cylinders;
            this.camInUse = camInUse;
            this.acInUse = acInUse;
            this.totalFields = totalFields;
        }
    }

    private static final Pattern PER_CYL =
            Pattern.compile("^(coilState|injectorState|cylinderRpm|cylinderRpmDelta|mapPrePerCylinder|m_knockCyl|injections|injDipHealth|injDipVolts|ignitions|injectionMass|ignitionAdvanceCyl|misfireRate|sparkDuration)(\\d+)$");
    private static final Pattern VVT_CAM =
            Pattern.compile("^(vvtStatus|vvtChannel|vvtEventRiseCounter|vvtEventFallCounter)(\\d+)");
    // Per-decoder trigger channels: vvt1i = cam 1, vvt1e = cam 2, vvt2i = cam 3, vvt2e = cam 4 (camInputs1-4).
    private static final Pattern VVT_DECODER = Pattern.compile("^vvt([12])([ie])[A-Za-z_]");
    private static final Pattern VVT_TARGETS = Pattern.compile("^vvtTargets(\\d+)$");
    private static final Pattern VVT_POS = Pattern.compile("^vvtPositionB([12])([IE])$");
    private static final List<String> AC_FIELDS = Arrays.asList(
            "acPressure", "rawAcPressure", "acButtonState", "acCompressorState", "acPressureTooLow", "acPressureTooHigh",
            "m_acEnabled", "engineTooSlow", "engineTooFast", "noClt", "engineTooHot", "tpsTooHigh", "isDisabledByLua",
            "targetRpmAc", "fan1enabledForAc", "fan2enabledForAc", "waterPumpenabledForAc", "waterPump2enabledForAc");

    private ExclusionRules() {
    }

    /** Reads feature_rules.tsv style lines. Lines starting with # and blank lines are skipped. */
    public static List<FeatureRule> loadRules(InputStream in) throws IOException {
        List<FeatureRule> rules = new ArrayList<>();
        if (in == null) {
            return rules;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\t", -1);
                if (p.length != 4) continue;
                rules.add(new FeatureRule(p[0].trim(), p[1].trim(), p[2].trim(), Pattern.compile(p[3].trim())));
            }
        }
        return rules;
    }

    /** Reads debug_fields.txt: one regular expression per line, # comments. */
    public static List<Pattern> loadDebugPatterns(InputStream in) throws IOException {
        List<Pattern> patterns = new ArrayList<>();
        if (in == null) {
            return patterns;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String p = line.trim();
                if (p.isEmpty() || p.startsWith("#")) continue;
                patterns.add(Pattern.compile(p));
            }
        }
        return patterns;
    }

    /** fields: pairs of {variable name, label}, in log order. */
    public static Result evaluate(Tune tune, List<String[]> fields, List<FeatureRule> rules) {
        return evaluate(tune, fields, rules, new ArrayList<Pattern>());
    }

    /** Reads field_classes.tsv: field, label, class. # comments. Unlisted fields have no class. */
    public static Map<String, String> loadFieldClasses(InputStream in) throws IOException {
        Map<String, String> classes = new HashMap<>();
        if (in == null) {
            return classes;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\t", -1);
                if (p.length >= 3) classes.put(p[0].trim(), p[2].trim());
            }
        }
        return classes;
    }

    /** debugPatterns empty = keep debugging fields; non-empty = exclude fields matching any pattern. */
    public static Result evaluate(Tune tune, List<String[]> fields, List<FeatureRule> rules,
                                  List<Pattern> debugPatterns) {
        return evaluate(tune, fields, rules, debugPatterns, new HashMap<String, String>(), new HashSet<String>(),
                new HashSet<String>(Arrays.asList(ALL_FITTED)));
    }

    /** excludedClasses: field classes (DEBUG, REVIEW, ...) to exclude; classes come from field_classes.tsv. */
    public static Result evaluate(Tune tune, List<String[]> fields, List<FeatureRule> rules,
                                  List<Pattern> debugPatterns, Map<String, String> classes,
                                  Set<String> excludedClasses) {
        return evaluate(tune, fields, rules, debugPatterns, classes, excludedClasses,
                new HashSet<String>(Arrays.asList(ALL_FITTED)));
    }

    /** fittedFeatures: names such as "mega_epic" and "lua" that the user says are in use. */
    public static Result evaluate(Tune tune, List<String[]> fields, List<FeatureRule> rules,
                                  List<Pattern> debugPatterns, Map<String, String> classes,
                                  Set<String> excludedClasses, Set<String> fittedFeatures) {
        double[] ports = readPortsEnabled(tune);
        int cyl = (int) Math.round(readNumber(tune, "cylindersCount"));
        boolean[] camInUse = new boolean[5];
        for (int i = 1; i <= 4; i++) {
            String pin = readText(tune, "camInputs" + i);
            String mode = readText(tune, "vvtMode" + i);
            camInUse[i] = isSet(pin) || (!"".equals(mode) && !INACTIVE.equals(mode));
        }
        boolean acInUse = isSet(readText(tune, "acSwitch"));

        Result result = new Result(cyl, camInUse, acInUse, fields.size());
        for (String[] field : fields) {
            String var = field[0];
            String reason = reasonFor(var, cyl, camInUse, acInUse, tune, rules, debugPatterns, classes, excludedClasses,
                    ports, fittedFeatures);
            if (reason != null) {
                result.excludedVars.add(var);
                result.excludedLabels.add(field[1]);
                result.excludedReasons.add(reason);
            }
        }
        // Sort alphabetically by label (case-insensitive) to match TS log profile list order.
        java.util.List<Integer> order = new java.util.ArrayList<Integer>();
        for (int i = 0; i < result.excludedLabels.size(); i++) order.add(Integer.valueOf(i));
        java.util.Collections.sort(order, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                int c = result.excludedLabels.get(a.intValue()).compareToIgnoreCase(result.excludedLabels.get(b.intValue()));
                if (c != 0) return c;
                return result.excludedLabels.get(a.intValue()).compareTo(result.excludedLabels.get(b.intValue()));
            }
        });
        java.util.List<String> sv = new java.util.ArrayList<String>(result.excludedVars);
        java.util.List<String> sl = new java.util.ArrayList<String>(result.excludedLabels);
        java.util.List<String> sr = new java.util.ArrayList<String>(result.excludedReasons);
        result.excludedVars.clear();
        result.excludedLabels.clear();
        result.excludedReasons.clear();
        for (int k = 0; k < order.size(); k++) {
            int i = order.get(k).intValue();
            result.excludedVars.add(sv.get(i));
            result.excludedLabels.add(sl.get(i));
            result.excludedReasons.add(sr.get(i));
        }
        return result;
    }

    /** Returns why the field does not apply, or null if it should stay logged. */
    static String reasonFor(String var, int cyl, boolean[] camInUse, boolean acInUse, Tune tune,
                            List<FeatureRule> rules, List<Pattern> debugPatterns,
                            Map<String, String> classes, Set<String> excludedClasses,
                            double[] ports, Set<String> fittedFeatures) {
        for (Pattern debug : debugPatterns) {
            if (debug.matcher(var).find()) {
                return "Debugging field";
            }
        }
        String fieldClass = classes.get(var);
        if (fieldClass != null && excludedClasses.contains(fieldClass)) {
            return "DEBUG".equals(fieldClass) ? "Debugging field" : fieldClass + " field (not yet classified)";
        }
        Matcher m = PER_CYL.matcher(var);
        if (cyl > 0 && m.matches() && Integer.parseInt(m.group(2)) > cyl) {
            return "more cylinders than " + cyl;
        }
        m = VVT_CAM.matcher(var);
        if (m.find() && !camInUse[Integer.parseInt(m.group(2))]) {
            return "VVT cam " + m.group(2) + " not in use";
        }
        m = VVT_DECODER.matcher(var);
        if (m.find()) {
            int cam = ("1".equals(m.group(1)) ? 0 : 2) + ("i".equals(m.group(2)) ? 1 : 2);
            if (!camInUse[cam]) {
                return "VVT cam " + cam + " not in use";
            }
        }
        m = VVT_TARGETS.matcher(var);
        if (m.matches() && !camInUse[Integer.parseInt(m.group(1))]) {
            return "VVT cam " + m.group(1) + " not in use";
        }
        m = VVT_POS.matcher(var);
        if (m.matches()) {
            int cam = ("1".equals(m.group(1)) ? 0 : 2) + ("I".equals(m.group(2)) ? 1 : 2);
            if (!camInUse[cam]) {
                return "VVT cam " + cam + " not in use";
            }
        }
        if (!acInUse && AC_FIELDS.contains(var)) {
            return "A/C not configured";
        }
        m = PORT_OUT.matcher(var);
        if (m.matches() && ports != null) {
            int port = Integer.parseInt(m.group(1));
            if (port >= 1 && port <= ports.length && ports[port - 1] == 0) {
                return "Programmable port " + port + " not enabled";
            }
        }
        for (FeatureRule rule : rules) {
            if (!rule.variables.matcher(var).find()) continue;
            if (rule.setting.startsWith("@feature:")) {
                String name = rule.setting.substring("@feature:".length());
                if (!fittedFeatures.contains("*") && !fittedFeatures.contains(name)) {
                    return rule.feature + " not used";
                }
            } else if (isDisabled(rule, tune, fittedFeatures)) {
                return rule.feature + " not used";
            }
        }
        return null;
    }

    static final String[] ALL_FITTED = {"*"};
    private static final Pattern PORT_OUT = Pattern.compile("^pOut(\\d+)$");

    /** portsEnabled (80 rows) from the tune, or null if it cannot be read. Missing = never excludes. */
    static double[] readPortsEnabled(Tune tune) {
        if (!tune.has("portsEnabled")) return null;
        String[] tokens;
        try {
            tokens = tune.text("portsEnabled").trim().split("[\\s,]+");
        } catch (RuntimeException e) {
            return null;
        }
        if (tokens.length < 80) return null;
        double[] values = new double[80];
        try {
            for (int i = 0; i < 80; i++) values[i] = Double.parseDouble(tokens[i]);
        } catch (NumberFormatException e) {
            return null;
        }
        return values;
    }

    /** Special settings: "@always" = never written by firmware; "@egt" = no EGT input configured;
     *  "@cel" = every check-engine-light check is switched off; "@accel" = no accelerometer configured;
     *  "@gps" = no GPS source configured; "@hpfp" = no cam-driven HPFP configured;
     *  "@gppwmN" = GPPWM channel N has no output pin assigned;
     *  "@sensor:..." = no input pin/ADC channel and no CAN sensor override for the sensor;
     *  "@pin:SETTING" = that output/input pin is unassigned (a missing setting counts as unassigned);
     *  "@mathN" = math channel N has no function selected;
     *  "@gear" = the internal gear detector is off and no CAN/Lua source owns the gear;
     *  "@nologicoutputs" = every logic output is switched off; "@speedrefs", "@o2heater",
     *  "@dcidle", "@steering", "@mc33810", "@powervalve", "@mapvvt" group related hardware;
     *  "@flex" = flex fuel disabled or no input pin and no CAN ethanol override. */
    static boolean isDisabled(FeatureRule rule, Tune tune, Set<String> fittedFeatures) {
        if ("@always".equals(rule.setting)) {
            return true;
        }
        if (rule.setting.startsWith("@sensor:") || rule.setting.startsWith("@pin:")) {
            return sensorNotConfigured(tune, rule.setting.substring(rule.setting.indexOf(':') + 1));
        }
        if (rule.setting.startsWith("@pinpresent:")) {
            String setting = rule.setting.substring("@pinpresent:".length());
            return tune.has(setting) && !inputAssigned(tune.text(setting));
        }
        if (rule.setting.startsWith("@math")) {
            String channel = rule.setting.substring("@math".length());
            return !tune.has("mathChannels" + channel + "_function")
                    || "None".equals(cleanText(tune.text("mathChannels" + channel + "_function")));
        }
        if ("@gear".equals(rule.setting)) {
            return gearNotConfigured(tune, fittedFeatures);
        }
        if ("@nologicoutputs".equals(rule.setting)) {
            return allLogicOutputsOff(tune);
        }
        if ("@speedrefs".equals(rule.setting)) {
            return vssNotConfigured(tune) && wheelSpeedNotConfigured(tune);
        }
        if ("@o2heater".equals(rule.setting)) {
            return sensorNotConfigured(tune, "o2heaterPin") && !yesNoFlag(tune, "forceO2Heating");
        }
        if ("@dcidle".equals(rule.setting)) {
            return !etbFunctionUsed(tune, "Idle Valve");
        }
        if ("@steering".equals(rule.setting)) {
            return steeringNotConfigured(tune);
        }
        if ("@mc33810".equals(rule.setting)) {
            return mc33810NotConfigured(tune);
        }
        if ("@stepperidle".equals(rule.setting)) {
            boolean saw = tune.has("useStepperIdle") || tune.has("useHbridgesToDriveIdleStepper")
                    || tune.has("useRawOutputToDriveIdleStepper");
            if (!saw) return false;
            return !flagSet(tune, "useStepperIdle")
                    && !flagSet(tune, "useHbridgesToDriveIdleStepper")
                    && !flagSet(tune, "useRawOutputToDriveIdleStepper");
        }

        if (rule.setting.startsWith("@rawAfrNoAnalog:")) {
            return rawAfrNotApplicable(tune, rule.setting.substring("@rawAfrNoAnalog:".length()));
        }
        if ("@powervalve".equals(rule.setting)) {
            return !etbFunctionUsed(tune, "Power valve")
                    && sensorNotConfigured(tune, "powerValvePositionSensor");
        }
        if ("@mapvvt".equals(rule.setting)) {
            return !"Sync by MAP".equals(readText(tune, "vvtMode1"));
        }
        if ("@baroDigital".equals(rule.setting)) {
            return "Digital LPS2x (default)".equals(readText(tune, "baroSensor_hwChannel"));
        }
        if ("@flex".equals(rule.setting)) {
            return flexNotConfigured(tune);
        }
        if ("@gps".equals(rule.setting)) {
            return !gpsConfigured(tune);
        }
        if ("@hpfp".equals(rule.setting)) {
            return hpfpNotConfigured(tune);
        }
        if (rule.setting.startsWith("@gppwm")) {
            return gppwmChannelUnused(tune, rule.setting.substring("@gppwm".length()));
        }
        if (rule.setting.startsWith("@usercounter")) {
            return userCounterUnused(tune, rule.setting.substring("@usercounter".length()));
        }
        if ("@tcu".equals(rule.setting)) {
            return tcuNotConfigured(tune);
        }
        if ("@wastegate".equals(rule.setting)) {
            return wastegateNotConfigured(tune);
        }
        if ("@vss".equals(rule.setting)) {
            return vssNotConfigured(tune);
        }
        if ("@wheelspeed".equals(rule.setting)) {
            return wheelSpeedNotConfigured(tune);
        }
        if ("@egt".equals(rule.setting)) {
            return egtNotConfigured(tune);
        }
        if ("@cel".equals(rule.setting)) {
            return celNotConfigured(tune);
        }
        if ("@accel".equals(rule.setting)) {
            return accelerometerNotConfigured(tune);
        }
        if (!tune.has(rule.setting)) {
            // An absent hardware-channel selection (linear sensor) means the sensor is unassigned.
            return rule.setting.endsWith("_hwChannel");
        }
        Double numeric = parseNumber(rule.disabledValue);
        if (numeric != null) {
            return tune.number(rule.setting) == numeric;
        }
        return rule.disabledValue.equals(cleanText(tune.text(rule.setting)));
    }

    /** True when neither a GPS NMEA serial port nor the GPS traction-VSS source is configured. */
    private static boolean gpsConfigured(Tune tune) {
        if ("GPS".equals(readText(tune, "trac_vss_source"))) {
            return true;
        }
        for (int i = 1; i <= 8; i++) {
            if ("GPS NMEA".equals(readText(tune, "serialPortConfig" + i + "_function"))) {
                return true;
            }
        }
        return false;
    }

    /** True only when at least one HPFP lobe setting is present and every present one is zero. */
    private static boolean hpfpNotConfigured(Tune tune) {
        boolean sawSetting = false;
        for (String setting : new String[]{"hpfpCamLobes", "hpfp2CamLobes"}) {
            if (tune.has(setting)) {
                sawSetting = true;
                if (tune.number(setting) > 0) {
                    return false;
                }
            }
        }
        return sawSetting;
    }

    /** True when the GPPWM channel has no output pin selected (missing means the channel is unused). */
    private static boolean gppwmChannelUnused(Tune tune, String channel) {
        String pin = "gppwm" + channel + "_pin";
        if (!tune.has(pin)) {
            return true;
        }
        String value = cleanText(tune.text(pin));
        return value.isEmpty() || NONE.equals(value) || "None".equals(value) || "INVALID".equals(value);
    }

    /** @sensor spec: "setting|setting;CAN target|CAN target". The sensor is unconfigured when every
     *  input setting is unassigned (missing, empty, NONE, None or INVALID) and no CAN sensor input
     *  overrides one of the listed sensor targets. */
    private static boolean sensorNotConfigured(Tune tune, String spec) {
        int semicolon = spec.indexOf(';');
        String inputs = semicolon < 0 ? spec : spec.substring(0, semicolon);
        String canTargets = semicolon < 0 ? "" : spec.substring(semicolon + 1);

        for (String setting : inputs.split("\\|")) {
            if (setting.isEmpty()) continue;
            if (tune.has(setting) && inputAssigned(tune.text(setting))) {
                return false;
            }
        }

        if (!canTargets.isEmpty()) {
            return !canSensorOverride(tune, canTargets.split("\\|"));
        }
        return true;
    }

    private static boolean canSensorOverride(Tune tune, String[] targets) {
        for (int i = 1; i <= 8; i++) {
            String setting = "canSensorInputs" + i + "_sensor";
            if (!tune.has(setting)) continue;
            String value = cleanText(tune.text(setting));
            for (String target : targets) {
                if (target.equals(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Flex fuel needs flexEnabled and an input pin, unless a CAN ethanol override is configured. */
    private static boolean flexNotConfigured(Tune tune) {
        if (canSensorOverride(tune, new String[]{"Fuel ethanol percent"})) {
            return false;
        }
        return !"true".equals(readText(tune, "flexEnabled"))
                || sensorNotConfigured(tune, "flexSensorPin");
    }

    private static boolean inputAssigned(String value) {
        String v = cleanText(value);
        return !v.isEmpty() && !NONE.equals(v) && !"None".equals(v) && !"INVALID".equals(v);
    }

    /** True when neither SPI, analog nor BMW CAN source can provide accelerometer data. */
    private static boolean accelerometerNotConfigured(Tune tune) {
        if (!tune.has("useSpiImu") || !tune.has("canNbcType")) {
            return false;
        }
        if ("true".equals(readText(tune, "useSpiImu"))) {
            return false;
        }
        String nbc = readText(tune, "canNbcType");
        if ("BMW E46".equals(nbc) || "BMW E90".equals(nbc)) {
            return false;
        }
        return !analogChannelSet(tune, "analogAccelX_hwChannel")
                && !analogChannelSet(tune, "analogAccelY_hwChannel")
                && !analogChannelSet(tune, "analogAccelZ_hwChannel");
    }

    private static boolean analogChannelSet(Tune tune, String setting) {
        String value = readText(tune, setting);
        return isSet(value) && !"None".equals(value) && !"INVALID".equals(value);
    }

    private static boolean egtNotConfigured(Tune tune) {
        if (!tune.has("enableAemXSeriesEgt") || !tune.has("ecumasterEgtToCan")) {
            return false;
        }
        if (readText(tune, "enableAemXSeriesEgt").equals("true")
                || readText(tune, "ecumasterEgtToCan").equals("true")) {
            return false;
        }
        for (int i = 1; i <= 8; i++) {
            if (isSet(readText(tune, "max31855_cs" + i))) {
                return false;
            }
        }
        return true;
    }

    static final String[] CEL_SETTINGS = {
            "cel_sensor_checking", "cel_map_sensor_checking", "cel_iat_sensor_checking", "cel_clt_sensor_checking",
            "cel_tps_sensor_checking", "cel_battery_sensor_checking", "cel_afr0_sensor_checking",
            "cel_sync_loss_sensor_checking", "cel_error_codes_checking", "cel_oil_temp_sensor_checking",
            "cel_oil_pressure_sensor_checking", "cel_fuel_pressure_sensor_checking", "cel_maf_sensor_checking",
            "cel_any_cut_checking", "cel_fuel_pump_prime_checking", "cel_shiftlight_checking",
            "cel_misfire_checking", "cel_on_not_running"};

    /** True only when every CEL check setting is present and switched off. */
    private static boolean celNotConfigured(Tune tune) {
        for (String setting : CEL_SETTINGS) {
            if (!tune.has(setting) || "true".equals(readText(tune, setting))) {
                return false;
            }
        }
        return true;
    }

    private static Double parseNumber(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static boolean isSet(String pin) {
        return !NONE.equals(pin) && !"".equals(pin);
    }

    private static String cleanText(String s) {
        return s == null ? "" : s.trim().replace("\"", "");
    }

    /** No VSS pin and no CAN vehicle speed. Missing settings never exclude. */
    private static boolean vssNotConfigured(Tune tune) {
        if (!tune.has("vehicleSpeedSensorInputPin") && !tune.has("enableCanVss")) {
            return false;
        }
        return !isSet(readText(tune, "vehicleSpeedSensorInputPin")) && !flagSet(tune, "enableCanVss")
                && !flagSet(tune, "customCanVSS");
    }

    /** Wheel speeds only feed traction control and wheel-slip; off without traction control or CAN wheel speeds. */
    private static boolean wheelSpeedNotConfigured(Tune tune) {
        if (!tune.has("tractionControlEnabled")) {
            return false;
        }
        if (flagSet(tune, "tractionControlEnabled")) {
            return false;
        }
        return !flagSet(tune, "canVssFLEnabled") && !flagSet(tune, "canVssFREnabled")
                && !flagSet(tune, "canVssRLEnabled") && !flagSet(tune, "canVssRREnabled");
    }

    /** A DC wastegate on an ETB output, or an assigned wastegate position sensor. Missing settings never exclude. */
    private static boolean wastegateNotConfigured(Tune tune) {
        if (!tune.has("etbFunctions1") && !tune.has("etbFunctions2") && !tune.has("wastegatePositionSensor")) {
            return false;
        }
        boolean dc = (tune.has("etbFunctions1") && "Wastegate".equalsIgnoreCase(cleanText(tune.text("etbFunctions1"))))
                || (tune.has("etbFunctions2") && "Wastegate".equalsIgnoreCase(cleanText(tune.text("etbFunctions2"))));
        return !dc && !(tune.has("wastegatePositionSensor") && inputAssigned(tune.text("wastegatePositionSensor")));
    }

    private static boolean flagSet(Tune tune, String name) {
        return tune.has(name) && "true".equalsIgnoreCase(cleanText(tune.text(name)));
    }

    /** Bit settings that the INI spells "yes"/"no" instead of "true"/"false". */
    private static boolean yesNoFlag(Tune tune, String name) {
        if (!tune.has(name)) return false;
        String v = cleanText(tune.text(name));
        return "true".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v);
    }

    /** True when any configured ETB function slot is set to the given function. */
    private static boolean etbFunctionUsed(Tune tune, String function) {
        for (String setting : new String[]{"etbFunctions1", "etbFunctions2"}) {
            if (tune.has(setting) && function.equalsIgnoreCase(cleanText(tune.text(setting)))) {
                return true;
            }
        }
        return false;
    }

    /** DetectedGear is stale when the internal detector is disabled and no CAN or Lua source owns it. */
    private static boolean gearNotConfigured(Tune tune, Set<String> fittedFeatures) {
        if (fittedFeatures.contains("*") || fittedFeatures.contains("lua")) {
            return false;
        }
        if (!tune.has("disableInternalGearDetector")
                || !"Enabled".equalsIgnoreCase(readText(tune, "disableInternalGearDetector"))) {
            return false;
        }
        if (tune.has("gearControllerMode") && !noneMode(tune, "gearControllerMode")) {
            return false;
        }
        return !canSensorOverride(tune, new String[]{"Detected gear"});
    }

    /** True only when every logic output setting is present and switched off. */
    private static boolean allLogicOutputsOff(Tune tune) {
        boolean sawSetting = false;
        for (int i = 1; i <= 10; i++) {
            String setting = "logicOutputs" + i + "_enable";
            if (!tune.has(setting)) continue;
            sawSetting = true;
            if (flagSet(tune, setting)) return false;
        }
        return sawSetting;
    }

    /** Steering angle comes from its analog channel, a CAN sensor override, or the BMW E90 IMU. */
    private static boolean steeringNotConfigured(Tune tune) {
        if (!tune.has("steeringAngle_hwChannel") && !tune.has("canNbcType")) {
            return false;
        }
        if (analogChannelSet(tune, "steeringAngle_hwChannel")) {
            return false;
        }
        if ("BMW E90".equals(readText(tune, "canNbcType"))) {
            return false;
        }
        return !canSensorOverride(tune, new String[]{"Steering angle"});
    }

    /** rawAfrN is analog-WB raw voltage. Not applicable when CAN WB is defined for the channel and no analog WB is defined. */
    private static boolean rawAfrNotApplicable(Tune tune, String channel) {
        int ch = Integer.parseInt(channel);
        boolean analogConfigured;
        boolean canWbDefined;
        if (ch == 1) {
            analogConfigured = analogChannelSet(tune, "afr_hwChannel");
            canWbDefined = canWboTypeActive(tune, "canWbo1_type") || flagSet(tune, "enableAemXSeries");
        } else if (ch == 2) {
            analogConfigured = analogChannelSet(tune, "afr_hwChannel2");
            canWbDefined = canWboTypeActive(tune, "canWbo2_type") || flagSet(tune, "enableAemXSeries");
        } else {
            analogConfigured = false;
            canWbDefined = (tune.has("canWbo" + ch + "Enabled") && !"Disabled".equalsIgnoreCase(readText(tune, "canWbo" + ch + "Enabled")))
                    || flagSet(tune, "enableAemXSeries");
        }
        return canWbDefined && !analogConfigured;
    }

    private static boolean canWboTypeActive(Tune tune, String setting) {
        if (!tune.has(setting)) return false;
        String v = cleanText(tune.text(setting));
        return !v.isEmpty() && !"Disabled/Analog".equalsIgnoreCase(v) && !"None".equalsIgnoreCase(v) && !"Disabled".equalsIgnoreCase(v);
    }

    /** MC33810 spark-duration channels exist only when at least one chip-select pin is assigned. */
    private static boolean mc33810NotConfigured(Tune tune) {
        boolean saw = false;
        for (int i = 1; i <= 4; i++) {
            String setting = "mc33810_cs" + i;
            if (!tune.has(setting)) continue;
            saw = true;
            if (inputAssigned(tune.text(setting))) {
                return false;
            }
        }
        return saw;
    }

    private static boolean tcuNotConfigured(Tune tune) {
        if (!tune.has("transmissionControllerMode") && !tune.has("gearControllerMode")) {
            return false;
        }
        return noneMode(tune, "transmissionControllerMode") && noneMode(tune, "gearControllerMode");
    }

    private static boolean noneMode(Tune tune, String name) {
        return !tune.has(name) || "none".equalsIgnoreCase(cleanText(tune.text(name)));
    }

    private static boolean userCounterUnused(Tune tune, String index) {
        String base = "userCounters" + index + "_";
        if (!tune.has(base + "incPin") && !tune.has(base + "decPin") && !tune.has(base + "rstPin")) {
            return false;
        }
        return NONE.equals(readText(tune, base + "incPin")) && NONE.equals(readText(tune, base + "decPin"))
                && NONE.equals(readText(tune, base + "rstPin"));
    }

    private static String readText(Tune tune, String name) {
        if (!tune.has(name)) {
            return name.startsWith("vvtMode") ? INACTIVE : NONE;
        }
        return cleanText(tune.text(name));
    }

    private static double readNumber(Tune tune, String name) {
        return tune.has(name) ? tune.number(name) : 0;
    }
}
