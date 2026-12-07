package com.epicefi.logprofile;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Runs without TunerStudio. Usage: LogProfileTests <logfields.tsv> [optional real project.properties] */
public class LogProfileTests {
    private static int passed = 0;
    private static int failed = 0;
    private static List<ExclusionRules.FeatureRule> RULES = new ArrayList<>();
    private static List<java.util.regex.Pattern> DEBUG = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Path fieldsPath = Paths.get(args.length > 0 ? args[0] : "resources/logfields.tsv");
        List<String[]> fields = readFields(fieldsPath);
        check(fields.size() > 2000, "field list loaded (" + fields.size() + ")");
        try (java.io.InputStream in = new java.io.FileInputStream(fieldsPath.resolveSibling("feature_rules.tsv").toFile())) {
            RULES = ExclusionRules.loadRules(in);
        }
        check(RULES.size() >= 30, "feature rules loaded (" + RULES.size() + ")");
        try (java.io.InputStream in = new java.io.FileInputStream(fieldsPath.resolveSibling("debug_fields.txt").toFile())) {
            DEBUG = ExclusionRules.loadDebugPatterns(in);
        }
        check(DEBUG.size() >= 5, "debug patterns loaded (" + DEBUG.size() + ")");
        allFeaturesOff(fields);
        debugFieldsToggle(fields);
        featureRuleKeepsEnabledFeature(fields);
        featureRuleIgnoresMissingSetting(fields);
        stagedInjectionControlsInjectorState(fields);
        canMatchKeepsFrameDiagnostics(fields);
        sensorPresenceGatesSensorFields(fields);
        tasklistFieldGroups(fields);

        tuneScenarioFourCylinderOneCam(fields);
        tuneScenarioEightCylinderThreeCamsWithAc(fields);
        tuneScenarioMissingParameters(fields);
        writerKeyAndValueEscaping();
        writerReplacesLineInPlace();
        writerAppendsWhenMissing();
        writerKeepsCrLf();
        pendingFileFormat();
        if (args.length > 1) {
            realProjectFile(Paths.get(args[1]));
        }

        System.out.println();
        java.util.Map<String, String> classes;
        try (java.io.InputStream in = new java.io.FileInputStream(fieldsPath.resolveSibling("field_classes.tsv").toFile())) {
            classes = ExclusionRules.loadFieldClasses(in);
        }
        int debugCount = 0, reviewCount = 0;
        for (String c : classes.values()) {
            if ("DEBUG".equals(c)) debugCount++;
            if ("REVIEW".equals(c)) reviewCount++;
        }
        check(debugCount == 274, "field_classes.tsv has 274 DEBUG fields (got " + debugCount + ")");
        check(reviewCount == 38, "field_classes.tsv has 38 REVIEW fields (got " + reviewCount + ")");
        Map<String, String> allOff = allFeaturesOffTune();
        ExclusionRules.Result none = ExclusionRules.evaluate(new FakeTune(allOff), fields, RULES, new ArrayList<Pattern>(), classes, new java.util.HashSet<String>());
        check(!none.excludedVars.contains("presyncfuelcnt1") && !none.excludedVars.contains("u_o_c_0"), "class groups off: DEBUG and REVIEW fields kept");
        ExclusionRules.Result dbg = ExclusionRules.evaluate(new FakeTune(allOff), fields, RULES, new ArrayList<Pattern>(), classes, new java.util.HashSet<String>(java.util.Arrays.asList("DEBUG")));
        check(dbg.excludedVars.contains("presyncfuelcnt1") && dbg.excludedVars.contains("writingSdNow"), "DEBUG class excluded when its box is on");
        check(!dbg.excludedVars.contains("u_o_c_0"), "REVIEW fields kept when only the debug box is on");
        ExclusionRules.Result rev = ExclusionRules.evaluate(new FakeTune(allOff), fields, RULES, new ArrayList<Pattern>(), classes, new java.util.HashSet<String>(java.util.Arrays.asList("REVIEW")));
        check(rev.excludedVars.contains("u_o_c_0") && rev.excludedVars.contains("u_me_1_1123"), "REVIEW class excluded when its box is on");
        check(!rev.excludedVars.contains("presyncfuelcnt1"), "DEBUG fields kept when only the review box is on");
        check(!rev.excludedVars.contains("lambdaValue3") && !dbg.excludedVars.contains("lambdaValue3"), "OPERATION fields never excluded by class rules");
        check(!rev.excludedVars.contains("triggerPrimaryRise"), "trigger-logger fields never excluded by class");
        check(!dbg.excludedVars.contains("toothLogReady") && !dbg.excludedVars.contains("triggerScopeReady"), "trigger-logger fields never excluded by DEBUG class");
        Map<String, String> ut = allFeaturesOffTune();
        ut.put("userTable1Enabled", "false");
        ut.put("userTable2Enabled", "true");
        ut.put("userCurve1Enabled", "false");
        ut.put("userCurve2Enabled", "true");
        ut.put("userCounters1_incPin", "NONE");
        ut.put("userCounters1_decPin", "NONE");
        ut.put("userCounters1_rstPin", "NONE");
        ut.put("userCounters2_incPin", "PA1");
        ut.put("userCounters2_decPin", "NONE");
        ut.put("userCounters2_rstPin", "NONE");
        ExclusionRules.Result user = ExclusionRules.evaluate(new FakeTune(ut), fields, RULES);
        check(user.excludedVars.contains("userTableXAxis1") && user.excludedVars.contains("userTableOutput1"), "user table 1 excluded when not enabled");
        check(!user.excludedVars.contains("userTableXAxis2") && !user.excludedVars.contains("userTableYAxis2"), "user table 2 kept when enabled");
        check(user.excludedVars.contains("userCurveXAxis1") && user.excludedVars.contains("userCurveOutput1"), "user curve 1 excluded when not enabled");
        check(!user.excludedVars.contains("userCurveXAxis2"), "user curve 2 kept when enabled");
        check(user.excludedVars.contains("userCounterValue1"), "user counter 1 excluded when no pin assigned");
        check(!user.excludedVars.contains("userCounterValue2"), "user counter 2 kept when an input pin is assigned");

        Map<String, String> tcuOff = allFeaturesOffTune();
        tcuOff.put("transmissionControllerMode", "None");
        tcuOff.put("gearControllerMode", "None");
        ExclusionRules.Result tcuNo = ExclusionRules.evaluate(new FakeTune(tcuOff), fields, RULES);
        check(tcuNo.excludedVars.contains("tcu_solenoid_1") && tcuNo.excludedVars.contains("transRange") && tcuNo.excludedVars.contains("transmissionIdleUpState"), "TCU and transmission fields excluded when no controller mode is set");
        check(!tcuNo.excludedVars.contains("transitionEventCode"), "throttle transition fields are not TCU fields");
        Map<String, String> tcuOn = allFeaturesOffTune();
        tcuOn.put("transmissionControllerMode", "Generic4");
        tcuOn.put("gearControllerMode", "None");
        ExclusionRules.Result tcuYes = ExclusionRules.evaluate(new FakeTune(tcuOn), fields, RULES);
        check(!tcuYes.excludedVars.contains("tcu_solenoid_1") && !tcuYes.excludedVars.contains("transRange"), "TCU fields kept when a transmission controller is set");
        ExclusionRules.Result cyl6 = ExclusionRules.evaluate(new FakeTune(allFeaturesOffTune()), fields, RULES);
        check(cyl6.excludedVars.contains("ignitions5") && cyl6.excludedVars.contains("injectionMass12"), "ignitions and injectionMass above the cylinder count excluded");
        check(!cyl6.excludedVars.contains("ignitions4") && !cyl6.excludedVars.contains("injectionMass1"), "ignitions and injectionMass within the cylinder count kept");
        StringBuilder zeros = new StringBuilder();
        for (int i = 0; i < 80; i++) zeros.append("0.0\n");
        Map<String, String> ports = allFeaturesOffTune();
        ports.put("portsEnabled", zeros.toString());
        ExclusionRules.Result portsOff = ExclusionRules.evaluate(new FakeTune(ports), fields, RULES);
        check(portsOff.excludedVars.contains("pOut1") && portsOff.excludedVars.contains("pOut80"), "pOut excluded for ports that are not enabled");
        Map<String, String> port1 = allFeaturesOffTune();
        port1.put("portsEnabled", "1.0 0.0\n" + zeros.toString().substring(6));
        ExclusionRules.Result portOn = ExclusionRules.evaluate(new FakeTune(port1), fields, RULES);
        check(!portOn.excludedVars.contains("pOut1") && portOn.excludedVars.contains("pOut2"), "pOut kept only for the enabled port");
        Map<String, String> noPorts = allFeaturesOffTune();
        ExclusionRules.Result noTable = ExclusionRules.evaluate(new FakeTune(noPorts), fields, RULES);
        check(!noTable.excludedVars.contains("pOut1"), "pOut kept when portsEnabled cannot be read");
        ExclusionRules.Result featOff = ExclusionRules.evaluate(new FakeTune(allFeaturesOffTune()), fields, RULES, new ArrayList<Pattern>(), new HashMap<String, String>(), new java.util.HashSet<String>(), new java.util.HashSet<String>());
        check(featOff.excludedVars.contains("MEGA_EPIC_1_A0") && featOff.excludedVars.contains("luaGauges1"), "MEGA_EPIC and Lua fields excluded when not fitted or in use");
        ExclusionRules.Result featOn = ExclusionRules.evaluate(new FakeTune(allFeaturesOffTune()), fields, RULES, new ArrayList<Pattern>(), new HashMap<String, String>(), new java.util.HashSet<String>(), new java.util.HashSet<String>(Arrays.asList("mega_epic", "lua")));
        check(!featOn.excludedVars.contains("MEGA_EPIC_1_A0") && !featOn.excludedVars.contains("luaGauges1"), "MEGA_EPIC and Lua fields kept when ticked");
        Map<String, String> one = allFeaturesOffTune();
        one.put("camInputs1", "Digital 1");
        one.put("camInputs2", "NONE");
        one.put("camInputs3", "NONE");
        one.put("camInputs4", "NONE");
        one.put("vvtMode1", "Ford Barra 3+1");
        one.put("vvtMode2", "Inactive");
        one.put("vehicleSpeedSensorInputPin", "NONE");
        one.put("enableCanVss", "false");
        one.put("customCanVSS", "false");
        one.put("tractionControlEnabled", "false");
        ExclusionRules.Result single = ExclusionRules.evaluate(new FakeTune(one), fields, RULES);
        check(!single.excludedVars.contains("vvt1ivvtCurrentPosition"), "VVT intake decoder kept when cam 1 is in use");
        check(single.excludedVars.contains("vvt1evvtCurrentPosition") && single.excludedVars.contains("vvt2ivvtCurrentPosition") && single.excludedVars.contains("vvt2evvtCurrentPosition"), "VVT decoders for unused cams excluded");
        check(single.excludedVars.contains("rawVss") && single.excludedVars.contains("VssAcceleration"), "VSS fields excluded without a VSS pin or CAN VSS");
        check(single.excludedVars.contains("wheelspeedFLerror") && single.excludedVars.contains("wheelSlipRatio"), "wheel speed and slip excluded without traction control or CAN wheel speeds");
        Map<String, String> vss = new HashMap<String, String>(one);
        vss.put("vehicleSpeedSensorInputPin", "Digital 2");
        vss.put("tractionControlEnabled", "true");
        ExclusionRules.Result vssOn = ExclusionRules.evaluate(new FakeTune(vss), fields, RULES);
        check(!vssOn.excludedVars.contains("rawVss") && !vssOn.excludedVars.contains("wheelSlipRatio"), "VSS and wheel speed kept when configured");
        Map<String, String> wg = allFeaturesOffTune();
        wg.put("etbFunctions1", "Throttle 1");
        wg.put("etbFunctions2", "Throttle 2");
        wg.put("veBlend1BlendMode", "false");
        wg.put("veBlend2BlendMode", "true");
        wg.put("tractionControlEnabled", "false");
        wg.put("torqueReductionEnabled", "false");
        ExclusionRules.Result wgNo = ExclusionRules.evaluate(new FakeTune(wg), fields, RULES);
        check(wgNo.excludedVars.contains("wastegateDcStatus_output") && wgNo.excludedVars.contains("rawWastegatePosition"), "wastegate fields excluded without a DC wastegate or position sensor");
        check(wgNo.excludedVars.contains("veBlendOutput1") && !wgNo.excludedVars.contains("veBlendOutput2"), "VE blend 1 excluded when its blend mode is off, blend 2 kept");
        check(wgNo.excludedVars.contains("tractionControlSparkSkip") && wgNo.excludedVars.contains("etb1tcEtbDrop"), "traction fields excluded when traction control is off");
        check(wgNo.excludedVars.contains("trqRedCutXaxisValue"), "torque reduction axis fields excluded when torque reduction is off");
        check(wgNo.excludedVars.contains("fuelTank1TripA") && wgNo.excludedVars.contains("vehicleSpeedKph1"), "fuel tank trips and wheel speeds excluded without their sensors");
        check(wgNo.excludedVars.contains("seconds") == false, "uptime is in the DEBUG class, not a feature rule");
        Map<String, String> wgOn = allFeaturesOffTune();
        wgOn.put("etbFunctions1", "Wastegate");
        wgOn.put("veBlend1BlendMode", "true");
        wgOn.put("tractionControlEnabled", "true");
        ExclusionRules.Result wgYes = ExclusionRules.evaluate(new FakeTune(wgOn), fields, RULES);
        check(!wgYes.excludedVars.contains("wastegateDcStatus_output") && !wgYes.excludedVars.contains("veBlendOutput1") && !wgYes.excludedVars.contains("tractionControlSparkSkip"), "wastegate, VE blend 1 and traction kept when enabled");
        int perfCount = 0;
        for (String c : classes.values()) if ("PERFORMANCE CALC".equals(c)) perfCount++;
        check(perfCount == 32, "field_classes.tsv has 32 PERFORMANCE CALC fields (got " + perfCount + ")");
        ExclusionRules.Result trgCheck = ExclusionRules.evaluate(new FakeTune(allFeaturesOffTune()), fields, RULES, new ArrayList<Pattern>(), classes, new java.util.HashSet<String>(Arrays.asList("DEBUG", "REVIEW")));
        check(!trgCheck.excludedVars.contains("trgvvtCurrentPosition") && !trgCheck.excludedVars.contains("trgsynchronizationCounter") && !trgCheck.excludedVars.contains("trgtriggerSyncGapRatio"), "trigger sync fields are never excluded");
        Map<String, String> kn = allFeaturesOffTune();
        kn.put("enableSoftwareKnock", "false");
        kn.put("launchControlEnabled", "false");
        kn.put("load_cell1_adcChannel", "NONE");
        ExclusionRules.Result knOff = ExclusionRules.evaluate(new FakeTune(kn), fields, RULES);
        check(knOff.excludedVars.contains("m_knockRetard") && knOff.excludedVars.contains("m_knockCyl1"), "knock fields excluded when software knock is off");
        check(knOff.excludedVars.contains("rpmLaunchCondition") && knOff.excludedVars.contains("tpsCondition"), "launch condition fields excluded when launch control is off");
        check(knOff.excludedVars.contains("rawLoadCell1") && knOff.excludedVars.contains("load_cell1_middle"), "load cell 1 fields excluded with no ADC channel");
        Map<String, String> knOn = allFeaturesOffTune();
        knOn.put("enableSoftwareKnock", "true");
        knOn.put("load_cell2_adcChannel", "Analog Volt 5");
        ExclusionRules.Result knYes = ExclusionRules.evaluate(new FakeTune(knOn), fields, RULES);
        check(!knYes.excludedVars.contains("m_knockRetard") && !knYes.excludedVars.contains("rawLoadCell2"), "knock and load cell 2 kept when enabled and assigned");
        System.out.println("passed " + passed + ", failed " + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    static Map<String, String> allFeaturesOffTune() {
        Map<String, String> t = new HashMap<>();
        t.put("cylindersCount", "4.0");
        t.put("camInputs1", "B11 - CMP/DIN6");
        t.put("camInputs2", "NONE");
        t.put("camInputs3", "NONE");
        t.put("camInputs4", "NONE");
        t.put("vvtMode1", "Single Tooth");
        t.put("vvtMode2", "Inactive");
        t.put("acSwitch", "NONE");
        for (String[] s : new String[][]{
                {"cruiseControlEnabled", "false"}, {"isBoostControlEnabled", "false"},
                {"launchControlEnabled", "false"}, {"antiLagEnabled", "false"},
                {"vvlControlEnabled", "false"}, {"torqueReductionEnabled", "false"},
                {"enableFan1", "false"}, {"enableFan2", "false"},
                {"enableWaterPump", "false"}, {"enableWaterPump2", "false"},
                {"isAlternatorControlEnabled", "false"}, {"etbFunctions2", "None"},
                {"enableStagedInjection", "false"}, {"ltft_enabled", "false"},
                {"nitrousControlEnabled", "false"}, {"vrThreshold1_enabled", "false"}}) {
            t.put(s[0], s[1]);
        }
        for (int i = 1; i <= 10; i++) t.put("logicOutputs" + i + "_enable", "false");
        for (int i = 1; i <= 8; i++) t.put("bitBuilders" + i + "_enable", "false");
        t.put("enableActuatorDipMonitor", "true");
        t.put("enableExternalKnockDigital", "false");
        // GPPWM channel 1 is the TMB headset volume control; channels 2-4 have no pin.
        t.put("gppwm1_pin", "Knock headset volume control");
        t.put("gppwm2_pin", "None");
        t.put("gppwm3_pin", "None");
        t.put("gppwm4_pin", "None");
        // GPS, Honda K, Hella OPS+T and HPFP all off
        t.put("trac_vss_source", "VSS Sensor");
        for (int i = 1; i <= 8; i++) t.put("serialPortConfig" + i + "_function", "None");
        t.put("hondaK", "false");
        t.put("hellaOpsTPin", "NONE");
        t.put("hellaOpsTFuelPin", "NONE");
        t.put("hpfpCamLobes", "0.0");
        t.put("hpfp2CamLobes", "0.0");
        t.put("enableAemXSeriesEgt", "false");
        t.put("ecumasterEgtToCan", "false");
        for (int i = 1; i <= 8; i++) t.put("max31855_cs" + i, "NONE");
        for (int i = 1; i <= 4; i++) t.put("freqDCSensorInputPin" + i, "NONE");
        for (int i = 1; i <= 3; i++) t.put("fuelTankSize" + i, "0.0");
        t.put("enablePerformanceTiming", "false");
        t.put("assistedEtbTuningEnabled", "false");
        t.put("canButtonBoxEnabled", "false");
        t.put("canMatchEnabled", "false");
        t.put("canCheckedDigitalEnable", "false");
        t.put("canCheckedAnalogEnable", "false");
        t.put("canNbcType", "None");
        t.put("useSpiImu", "false");
        for (int i = 1; i <= 8; i++) t.put("canAnalogInputs" + i + "_id", "0.0");
        for (String cel : ExclusionRules.CEL_SETTINGS) t.put(cel, "false");
        // Analog sensor presence as in the TEST tune; sensors not listed here are unassigned.
        t.put("tps1_1AdcChannel", "Analog Volt 3");
        t.put("tps1_2AdcChannel", "Analog Volt 4");
        t.put("tps2_1AdcChannel", "Analog Volt 7");
        t.put("tps2_2AdcChannel", "Analog Volt 8");
        t.put("throttlePedalPositionAdcChannel", "Analog Volt 1");
        t.put("throttlePedalPositionSecondAdcChannel", "Analog Volt 2");
        t.put("mafAdcChannel", "None");
        t.put("maf2AdcChannel", "None");
        t.put("map_sensorpre_hwChannel", "None");
        t.put("oilPressure_hwChannel", "Analog Volt 6");
        t.put("oilPressureSwitch", "NONE");
        t.put("lowPressureFuel_hwChannel", "Analog Volt 5");
        t.put("highPressureFuel_hwChannel", "Analog Volt 9");
        t.put("highPressureFuel2_hwChannel", "None");
        t.put("oilTempSensor_adcChannel", "None");
        t.put("fuelTempSensor_adcChannel", "None");
        t.put("ambientTempSensor_adcChannel", "None");
        t.put("flexSensorPin", "NONE");
        t.put("compressorDischargePressureChannel", "None");
        t.put("compressorDischargeTemperature_adcChannel", "None");
        t.put("coolantPressure_hwChannel", "None");
        for (int i = 1; i <= 8; i++) t.put("canSensorInputs" + i + "_sensor", "None");
        return t;
    }

    static void allFeaturesOff(List<String[]> fields) {
        System.out.println("all features off (TEST tune):");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(allFeaturesOffTune()), fields, RULES);
        check(r.excludedVars.size() == 957, "excludes 957 fields (got " + r.excludedVars.size() + ")");
        check(r.excludedVars.contains("performanceEighthMile") && r.excludedVars.contains("performancePeakAccel"), "performance timing fields excluded");
        check(r.excludedVars.contains("assistedEtbActive"), "assisted ETB fields excluded");
        check(r.excludedVars.contains("canButtonToggle6") && r.excludedVars.contains("canButtons18"), "CAN button box fields excluded");
        check(r.excludedVars.contains("CAN_CHECKED_D0") && r.excludedVars.contains("CAN_CHECKED_A7"), "CANchecked frames excluded");
        check(r.excludedVars.contains("lastCanFrameData0") && r.excludedVars.contains("lastCanFrameData7") && r.excludedVars.contains("lastCanMatchedKeycode"), "lastCanFrame* diagnostics excluded when CAN matching is off");
        check(r.excludedVars.contains("canAnalogInputs4"), "unused CAN analog input excluded");
        check(r.excludedVars.contains("can_blend_ve_1_toggle") && r.excludedVars.contains("can_call_counter") && r.excludedVars.contains("CANBUS_KB_1_D9"), "bench-only CAN channels excluded");
        check(r.excludedVars.contains("calibrationMode") && r.excludedVars.contains("VssAcceleration") && r.excludedVars.contains("ascReduction"), "calibration, VSS accel and ASC excluded");
        check(r.excludedVars.contains("cel_batv") && r.excludedVars.contains("cel_misfire"), "CEL fields excluded when every CEL check is off");
        check(r.excludedVars.contains("func7") && r.excludedVars.contains("egt3"), "reserved func and EGT channels excluded");
        check(r.excludedVars.contains("m_digitalKnockCount2"), "external digital knock excluded");
        check(r.excludedVars.contains("freqDCSensor2Frequency"), "frequency sensor 2 excluded");
        check(r.excludedVars.contains("fuelTank3TripB"), "fuel tank 3 trip excluded");
        check(r.excludedVars.contains("engineTooSlow") && r.excludedVars.contains("targetRpmAc"), "A/C-only fields excluded");
        check(!r.excludedVars.contains("coilDipDeadBits") && !r.excludedVars.contains("injDipVolts1"), "dip channels kept while dip monitor is on");
        check(!r.excludedVars.contains("ECU: CPU Temperature") && !r.excludedVars.contains("internalMcuTemperature"), "ECU health kept");
        check(r.excludedVars.contains("cc_engaged"), "cruise fields excluded");
        check(r.excludedVars.contains("boostStatus_output"), "boost fields excluded");        check(r.excludedVars.contains("isBoostControlled") && r.excludedVars.contains("hasInitBoost") && r.excludedVars.contains("timebasedBoostTimer"), "all Boost: fields excluded");
        check(r.excludedVars.contains("isPlantValid") && r.excludedVars.contains("isBelowClosedLoopThreshold") && r.excludedVars.contains("isZeroRpm"), "boost-owned is... fields excluded");
        check(r.excludedVars.contains("isLaunchCondition") && r.excludedVars.contains("isRpmLaunchLocked"), "launch is... fields excluded");
        check(r.excludedVars.contains("isAntilagCondition"), "isAntilagCondition excluded when ALS is off");
        check(r.excludedVars.contains("isVvlCondition") && r.excludedVars.contains("isVvlOverrideActive"), "VVL fields excluded");
        check(r.excludedVars.contains("isTorqueReductionTriggerPinValid") && r.excludedVars.contains("isFlatShiftConditionSatisfied"), "torque reduction / flat shift fields excluded");
        check(r.excludedVars.contains("antilagTriggered"), "antilagTriggered excluded when anti-lag is off");
        check(r.excludedVars.contains("accelerationLat") && r.excludedVars.contains("rawAnalogAccelZ"), "accelerometer fields excluded");
        check(r.excludedVars.contains("clutchPosition") && r.excludedVars.contains("rawClutchPosition"), "analog clutch pedal fields excluded");
        check(r.excludedVars.contains("isNitrousArmed"), "nitrous fields excluded");
        check(r.excludedVars.contains("logicOutput7"), "logic output 7 excluded");
        check(!r.excludedVars.contains("gppwmOutput1") && r.excludedVars.contains("gppwmOutput2") && r.excludedVars.contains("gppwmSwitch4"), "unused GPPWM channels excluded, channel 1 kept");
        check(r.excludedVars.contains("gyroYaw") && r.excludedVars.contains("accelerationLat"), "gyro grouped with accelerometer");
        check(r.excludedVars.contains("gps_speed") && r.excludedVars.contains("gps_latitude"), "GPS fields excluded without a GPS source");
        check(r.excludedVars.contains("hellaOpsTDiagnostics") && r.excludedVars.contains("hellaOpsTFuelDiagnostics"), "Hella OPS+T diagnostics excluded");
        check(r.excludedVars.contains("hondak_batLightIsOn") && r.excludedVars.contains("hondaK_buf16"), "Honda K fields excluded");
        check(r.excludedVars.contains("m_requested_pump") && r.excludedVars.contains("isHpfpActive") && r.excludedVars.contains("HpfdActivationPhase"), "HPFP fields excluded when no HPFP is configured");
        check(!r.excludedVars.contains("injections4") && r.excludedVars.contains("injections5") && r.excludedVars.contains("injections12"), "injections cut at the cylinder count");
        check(!r.excludedVars.contains("injDipHealth4") && r.excludedVars.contains("injDipHealth5") && r.excludedVars.contains("injDipHealth12"), "injector dip health cut at the cylinder count");
        check(!r.excludedVars.contains("injDipVolts4") && r.excludedVars.contains("injDipVolts5") && r.excludedVars.contains("injDipVolts12"), "injector dip volts cut at the cylinder count");
        check(!r.excludedVars.contains("TPS2Value") && !r.excludedVars.contains("tps2Split"), "TPS2 kept while its ADC channels are assigned");
        check(!r.excludedVars.contains("tps2ADC") && !r.excludedVars.contains("rawTps1Secondary") && !r.excludedVars.contains("tps1Split"), "TPS1 secondary kept while its ADC channel is assigned");
        check(!r.excludedVars.contains("throttlePedalPosition") && !r.excludedVars.contains("isPedalError"), "throttle pedal kept while its ADC channels are assigned");
        check(!r.excludedVars.contains("oilPressure") && !r.excludedVars.contains("lowFuelPressure") && !r.excludedVars.contains("highFuelPressure"), "oil and fuel pressure kept while their ADC channels are assigned");
        check(r.excludedVars.contains("oilTemp") && r.excludedVars.contains("rawOilTemperature"), "oil temperature excluded without an ADC channel");
        check(r.excludedVars.contains("flexPercent") && r.excludedVars.contains("rawFlexFreq") && r.excludedVars.contains("isFlexError"), "flex fuel excluded without a sensor pin");
        check(r.excludedVars.contains("mafMeasured") && r.excludedVars.contains("rawMaf"), "MAF excluded without an ADC channel");
        check(r.excludedVars.contains("MAPPREValue") && r.excludedVars.contains("mapPrePerCylinder1"), "pre-throttle MAP excluded without an ADC channel");
        int fuelSec = r.excludedVars.indexOf("fuelPulseSecondary");
        check(!r.excludedVars.contains("injectorState1"), "primary injector state kept regardless of staged injection");
        check(fuelSec >= 0 && r.excludedReasons.get(fuelSec).equals("Staged injection not used"), "stage-2 pulse/duty fields excluded when staged injection is off");
        check(!r.excludedVars.contains("etb1trim"), "ETB 1 kept (ETB 1 is in use)");
        check(!r.excludedVars.contains("vvtStatus1_pTerm"), "VVT 1 kept");
        int idx = r.excludedVars.indexOf("cc_engaged");
        check(idx >= 0 && r.excludedReasons.get(idx).equals("Cruise control not used"), "reason names the feature");
    }

    static void debugFieldsToggle(List<String[]> fields) {
        System.out.println("debugging fields checkbox:");
        Map<String, String> t = allFeaturesOffTune();
        ExclusionRules.Result kept = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);
        ExclusionRules.Result dropped = ExclusionRules.evaluate(new FakeTune(t), fields, RULES, DEBUG);
        check(!kept.excludedVars.contains("debugTimer3") && !kept.excludedVars.contains("timeGaps500ms"), "debug fields kept when the checkbox is off");
        check(!kept.excludedVars.contains("hwEventCounters1") && !kept.excludedVars.contains("hwEventCounters4"), "hardware event counters kept when the checkbox is off");
        check(dropped.excludedVars.contains("debugTimer3") && dropped.excludedVars.contains("timeGaps500ms"), "debug fields excluded when the checkbox is on");
        check(dropped.excludedVars.contains("hwEventCounters1") && dropped.excludedVars.contains("hwEventCounters4"), "hardware event counters excluded when the checkbox is on");
        check(dropped.excludedVars.contains("bootConfigBackupStatus") && dropped.excludedVars.contains("testBenchIter"), "bench and backup-status fields excluded");
        check(!dropped.excludedVars.contains("triggerPrimaryRise") && !dropped.excludedVars.contains("trgvvtToothPosition2"), "trigger logger / trigger-page fields stay in the log");
        check(!dropped.excludedVars.contains("toothLogReady") && !dropped.excludedVars.contains("triggerScopeReady") && !dropped.excludedVars.contains("trgsynchronizationCounter"), "trigger logger gates and sync counters stay in the log");
        check(dropped.excludedVars.size() == 1018, "debug group adds 61 fields (got " + dropped.excludedVars.size() + ")");
        int idx = dropped.excludedVars.indexOf("debugTimer3");
        check(idx >= 0 && dropped.excludedReasons.get(idx).equals("Debugging field"), "reason says debugging field");
        check(!dropped.excludedVars.contains("cel_batv") || dropped.excludedReasons.get(dropped.excludedVars.indexOf("cel_batv")).equals("Check engine light not used"), "debug group does not steal other reasons");
    }

    static void featureRuleKeepsEnabledFeature(List<String[]> fields) {
        System.out.println("feature enabled keeps its fields:");
        Map<String, String> t = allFeaturesOffTune();
        t.put("isBoostControlEnabled", "true");
        t.put("cruiseControlEnabled", "true");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);
        check(!r.excludedVars.contains("boostStatus_output"), "boost fields kept when boost is enabled");
        check(!r.excludedVars.contains("isPlantValid") && !r.excludedVars.contains("isZeroRpm"), "boost-owned is... fields kept when boost is enabled");
        check(!r.excludedVars.contains("cc_engaged"), "cruise fields kept when cruise is enabled");
        // can_blend_clboost/olboost stay excluded by the bench-only CAN rule even with boost on
        check(r.excludedVars.size() == 957 - 41 - 44 + 2, "only boost and cruise fields differ (got " + r.excludedVars.size() + ")");
    }

    static void stagedInjectionControlsInjectorState(List<String[]> fields) {
        System.out.println("staged injection gates injSt:");
        Map<String, String> t = allFeaturesOffTune();
        t.put("enableStagedInjection", "true");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);
        check(!r.excludedVars.contains("injectorState1") && !r.excludedVars.contains("injectorState4"), "injSt 1-4 kept when staged injection is on");
        check(r.excludedVars.contains("injectorState5") && r.excludedVars.contains("injectorState12"), "injSt beyond the cylinder count still excluded");
        check(!r.excludedVars.contains("actualLastInjectionStage2"), "stage 2 fields kept when staged injection is on");
        check(r.excludedVars.size() == 957 - 8, "staged injection adds back 8 stage-2/pulse fields (got " + r.excludedVars.size() + ")");
    }

    static void canMatchKeepsFrameDiagnostics(List<String[]> fields) {
        System.out.println("CAN match gates lastCanFrame diagnostics:");
        Map<String, String> t = allFeaturesOffTune();
        t.put("canMatchEnabled", "true");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);
        check(!r.excludedVars.contains("lastCanFrameData0") && !r.excludedVars.contains("lastCanMatchedRow") && !r.excludedVars.contains("canMatches"), "CAN match diagnostics kept when CAN matching is on");
        check(r.excludedVars.size() == 957 - 14, "only the 14 CAN match diagnostic fields differ (got " + r.excludedVars.size() + ")");
    }

    static void sensorPresenceGatesSensorFields(List<String[]> fields) {
        System.out.println("sensor presence gates sensor fields:");
        Map<String, String> t = allFeaturesOffTune();
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);
        check(!r.excludedVars.contains("TPS2Value") && !r.excludedVars.contains("tps2Split"), "TPS2 kept while its ADC channels are assigned");
        check(!r.excludedVars.contains("tps2ADC") && !r.excludedVars.contains("rawTps1Secondary"), "TPS1 secondary kept while its ADC channel is assigned");
        check(!r.excludedVars.contains("oilPressure") && !r.excludedVars.contains("lowFuelPressure") && !r.excludedVars.contains("highFuelPressure"), "oil and fuel pressure kept while their ADC channels are assigned");
        check(r.excludedVars.contains("oilTemp") && r.excludedVars.contains("rawOilTemperature"), "oil temperature excluded without an ADC channel");
        check(r.excludedVars.contains("flexPercent") && r.excludedVars.contains("rawFlexFreq") && r.excludedVars.contains("isFlexError"), "flex fuel excluded without a sensor pin");
        check(r.excludedVars.contains("mafMeasured") && r.excludedVars.contains("rawMaf"), "MAF excluded without an ADC channel");
        check(r.excludedVars.contains("MAPPREValue") && r.excludedVars.contains("mapPrePerCylinder1"), "pre-throttle MAP excluded without an ADC channel");
        check(r.excludedVars.contains("coolantPressure") && r.excludedVars.contains("ambientTemp"), "coolant pressure and ambient temp excluded without ADC channels");
        check(r.excludedVars.contains("auxTemp1") && r.excludedVars.contains("rawAuxLinear1") && r.excludedVars.contains("turboSpeed"), "aux temp/linear and turbo speed excluded without inputs");

        Map<String, String> etb2 = allFeaturesOffTune();
        etb2.put("etbFunctions2", "Throttle 2");
        ExclusionRules.Result r2 = ExclusionRules.evaluate(new FakeTune(etb2), fields, RULES);
        check(!r2.excludedVars.contains("TPS2Value") && !r2.excludedVars.contains("isTps2Error") && !r2.excludedVars.contains("tps12Split"), "TPS2 kept when a second ETB and its ADC channels are configured");
        check(!r2.excludedVars.contains("tps2ADC"), "TPS2 logging does not cut the TPS1 secondary ADC field");
        check(r2.excludedVars.size() == 957 - 23, "the 23 ETB 2 fields are kept (got " + r2.excludedVars.size() + ")");

        Map<String, String> cleared = allFeaturesOffTune();
        cleared.put("etbFunctions2", "Throttle 2");
        cleared.put("tps2_1AdcChannel", "None");
        cleared.put("tps2_2AdcChannel", "None");
        ExclusionRules.Result r2b = ExclusionRules.evaluate(new FakeTune(cleared), fields, RULES);
        check(r2b.excludedVars.contains("TPS2Value") && r2b.excludedVars.contains("isTps2Error"), "TPS2 excluded when its ADC channels are cleared");

        Map<String, String> can = allFeaturesOffTune();
        can.put("oilPressure_hwChannel", "None");
        can.put("canSensorInputs1_sensor", "Oil pressure");
        ExclusionRules.Result r3 = ExclusionRules.evaluate(new FakeTune(can), fields, RULES);
        check(!r3.excludedVars.contains("oilPressure") && !r3.excludedVars.contains("rawOilPressure"), "CAN sensor override keeps oil pressure logged");

        Map<String, String> pin = allFeaturesOffTune();
        pin.put("flexEnabled", "true");
        pin.put("flexSensorPin", "INJ6");
        ExclusionRules.Result r4 = ExclusionRules.evaluate(new FakeTune(pin), fields, RULES);
        check(!r4.excludedVars.contains("flexPercent"), "flex fuel kept when enabled and its input pin is assigned");
        check(r4.excludedVars.size() == 957 - 3, "only the three flex fields differ (got " + r4.excludedVars.size() + ")");

        Map<String, String> wbOff = allFeaturesOffTune();
        wbOff.put("enableAemXSeries", "false");
        ExclusionRules.Result wbNo = ExclusionRules.evaluate(new FakeTune(wbOff), fields, RULES);
        check(wbNo.excludedVars.contains("lambdaValue3") && wbNo.excludedVars.contains("rawAfr8"), "CAN wideband 3-8 excluded when CAN wideband is off");
        check(!wbNo.excludedVars.contains("lambdaValue") && !wbNo.excludedVars.contains("lambdaValue2"), "analog lambda 1-2 kept when CAN wideband is off");
        Map<String, String> wbOn = allFeaturesOffTune();
        wbOn.put("enableAemXSeries", "true");
        ExclusionRules.Result wbYes = ExclusionRules.evaluate(new FakeTune(wbOn), fields, RULES);
        check(!wbYes.excludedVars.contains("lambdaValue3") && !wbYes.excludedVars.contains("RealLambdaValue8"), "CAN wideband 3-8 kept when CAN wideband is on");
        Map<String, String> slotOff = allFeaturesOffTune();
        slotOff.put("enableAemXSeries", "true");
        slotOff.put("canWbo3Enabled", "Disabled");
        slotOff.put("canWbo4Enabled", "Enabled");
        ExclusionRules.Result slot = ExclusionRules.evaluate(new FakeTune(slotOff), fields, RULES);
        check(slot.excludedVars.contains("lambdaValue3") && slot.excludedVars.contains("wb3tempC") && slot.excludedVars.contains("wb3esr"), "CAN wideband 3 lambda, nernst, temp and ESR excluded when channel 3 is Disabled");
        check(!slot.excludedVars.contains("lambdaValue4") && !slot.excludedVars.contains("wb4esr"), "CAN wideband 4 kept when channel 4 is Enabled");
        check(!wbNo.excludedVars.contains("baroPressure") && !wbNo.excludedVars.contains("rawBaroVoltage"), "baro never excluded (TMB LPS2x)");

        Map<String, String> flexOff = allFeaturesOffTune();
        flexOff.put("flexEnabled", "false");
        flexOff.put("flexSensorPin", "INJ6");
        ExclusionRules.Result r5 = ExclusionRules.evaluate(new FakeTune(flexOff), fields, RULES);
        check(r5.excludedVars.contains("flexPercent") && r5.excludedVars.contains("isFlexError"), "flex fuel excluded when flexEnabled is off even with a pin");

        Map<String, String> flexCan = allFeaturesOffTune();
        flexCan.put("canSensorInputs1_sensor", "Fuel ethanol percent");
        ExclusionRules.Result r6 = ExclusionRules.evaluate(new FakeTune(flexCan), fields, RULES);
        check(!r6.excludedVars.contains("flexPercent") && !r6.excludedVars.contains("isFlexError"), "CAN ethanol override keeps flex fuel logged");

        Map<String, String> curve = allFeaturesOffTune();
        curve.put("etbFunctions2", "Throttle 2");
        curve.put("tps2_1AdcChannel", "None");
        curve.put("tps2_2AdcChannel", "None");
        curve.put("curveSensors3_hwChannel", "Analog Volt 7");
        ExclusionRules.Result r7 = ExclusionRules.evaluate(new FakeTune(curve), fields, RULES);
        check(!r7.excludedVars.contains("TPS2Value") && !r7.excludedVars.contains("tps2Split"), "curve-sensor TPS2 keeps the TPS2 fields logged");

        Map<String, String> pedalCurve = allFeaturesOffTune();
        pedalCurve.put("throttlePedalPositionAdcChannel", "None");
        pedalCurve.put("throttlePedalPositionSecondAdcChannel", "None");
        pedalCurve.put("curveSensors5_hwChannel", "Analog Volt 1");
        ExclusionRules.Result r8 = ExclusionRules.evaluate(new FakeTune(pedalCurve), fields, RULES);
        check(!r8.excludedVars.contains("throttlePedalPosition"), "curve-sensor pedal keeps the pedal fields logged");
    }

    static void tasklistFieldGroups(List<String[]> fields) {
        System.out.println("tasklist field groups:");
        Map<String, String> off = allFeaturesOffTune();
        off.put("misfireDetectionEnabled", "disabled");
        off.put("enableOnboardWideband", "false");
        off.put("enablePitLimiter", "false");
        off.put("sentInputPins1", "NONE");
        off.put("sst1AdcChannel", "None");
        off.put("sst2AdcChannel", "None");
        off.put("disableInternalGearDetector", "Enabled");
        off.put("gearControllerMode", "None");
        off.put("rotIdleEnabled", "false");
        off.put("useSpooledCurve", "false");
        off.put("ltitEnabled", "false");
        off.put("time_based_corrections", "false");
        off.put("timebasedDrivingSpeedLimitPin", "NONE");
        off.put("timebasedDrivenSpeedLimitPin", "NONE");
        off.put("ignBlend1BlendMode", "false");
        off.put("ignBlend2BlendMode", "false");
        off.put("AFRBlend1BlendMode", "false");
        for (int i = 1; i <= 4; i++) off.put("analogMultiSwitches" + i + "_channel_hwChannel", "None");
        for (int i = 1; i <= 8; i++) {
            off.put("auxAnalogInputs" + i, "None");
            off.put("mathChannels" + i + "_function", "None");
        }
        for (int i = 1; i <= 4; i++) {
            off.put("timingEdgeCaptureInputPin" + i, "NONE");
            off.put("randomFuelMultiplier" + i + "Pin", "NONE");
            off.put("randomIgnitionAdder" + i + "Pin", "NONE");
        }
        for (int i = 1; i <= 3; i++) off.put("genPurposeRpmLimit" + i + "Pin", "NONE");
        off.put("acrPin", "NONE");
        off.put("lowerWastegatePin", "NONE");
        off.put("o2heaterPin", "None");
        off.put("forceO2Heating", "no");
        off.put("starterControlPin", "NONE");
        off.put("starterRelayDisablePin", "NONE");
        off.put("startStopButtonPin", "NONE");
        off.put("idlePositionChannel", "None");
        off.put("etbFunctions1", "Throttle 1");
        off.put("etbFunctions2", "Throttle 2");
        off.put("powerValvePositionSensor", "None");
        off.put("steeringAngle_hwChannel", "None");
        off.put("fuelLevelSensor", "None");
        off.put("mc33810_cs1", "NONE");
        off.put("tcuInputSpeedSensorPin", "NONE");
        off.put("useStepperIdle", "false");
        off.put("useHbridgesToDriveIdleStepper", "false");
        off.put("useRawOutputToDriveIdleStepper", "false");
        off.put("vehicleSpeedSensorInputPin", "NONE");
        off.put("enableCanVss", "false");
        off.put("customCanVSS", "false");
        off.put("tractionControlEnabled", "false");
        for (String w : new String[]{"FL", "FR", "RL", "RR"}) off.put("canVss" + w + "Enabled", "false");
        for (int i = 1; i <= 10; i++) off.put("logicOutputs" + i + "_enable", "false");
        ExclusionRules.Result no = ExclusionRules.evaluate(new FakeTune(off), fields, RULES, new ArrayList<Pattern>(),
                new HashMap<String, String>(), new java.util.HashSet<String>(), new java.util.HashSet<String>());
        check(no.excludedVars.contains("misfireRate1") && no.excludedVars.contains("cylinderRpm1"), "misfire rate and cylinder RPM excluded when misfire detection is off");
        check(no.excludedVars.contains("obwbLambda") && no.excludedVars.contains("obwbIsValid"), "onboard wideband excluded when the controller is off");
        check(no.excludedVars.contains("pit_limiter_active") && no.excludedVars.contains("pit_limiter_level"), "pit limiter fields excluded when it is off");
        check(no.excludedVars.contains("value0") && no.excludedVars.contains("errorRate"), "SENT channels excluded when no SENT pin is assigned");
        check(no.excludedVars.contains("rawSst1Volts") && no.excludedVars.contains("sst2Fault"), "SST inputs excluded when their ADC channels are unassigned");
        check(no.excludedVars.contains("clutchSlipRatio") && no.excludedVars.contains("gear_up_rpm") && no.excludedVars.contains("detectedGear"), "gear detector internals and detected gear excluded when the internal detector is off");
        check(no.excludedVars.contains("rot_idle_engaged") && no.excludedVars.contains("rot_rev_limit_active"), "rotational idle fields excluded when it is off");
        check(no.excludedVars.contains("spooledLevel"), "spooled level excluded when the spool curve is off");
        check(no.excludedVars.contains("ltitCurrentCorrection") && no.excludedVars.contains("emaError"), "LTIT and emaError excluded when LTIT is off");
        check(no.excludedVars.contains("time_based_rpm_limit_active") && no.excludedVars.contains("tm_bsd_driving_spd_limit_active"), "time-based corrections and speed limits excluded when off");
        check(no.excludedVars.contains("ignBlendOutput1") && no.excludedVars.contains("ignBlendYAxis2") && no.excludedVars.contains("targetAfrBlendOutput1"), "blend tables excluded when their blend modes are off");
        check(no.excludedVars.contains("analogMultiSwitchPosition1") && no.excludedVars.contains("analogMultiSwitchVoltage4"), "analog multi-switches excluded without ADC channels");
        check(no.excludedVars.contains("rawAnalogInput1") && no.excludedVars.contains("rawAuxAnalog8"), "aux analog raw channels excluded without ADC channels");
        check(no.excludedVars.contains("timingEdge1Valid") && no.excludedVars.contains("timingEdge4WidthMs"), "timing edge channels excluded without capture pins");
        check(no.excludedVars.contains("genPurposeRpmLimit1Active") && no.excludedVars.contains("genPurposeRpmLimit3Active"), "general purpose RPM limit flags excluded without pins");
        check(no.excludedVars.contains("randomFuelMultiplier1") && no.excludedVars.contains("randomIgnitionAdder4"), "random fuel/ignition channels excluded without input pins");
        check(no.excludedVars.contains("mathOutputs1") && no.excludedVars.contains("mathOutputs8"), "math channels excluded when their function is None");
        check(no.excludedVars.contains("logicOutputIgnCut") && no.excludedVars.contains("logicOutputRpmLimit"), "logic-output cut flags excluded when every logic output is off");
        check(no.excludedVars.contains("acrActive") && no.excludedVars.contains("lwgDutyPct"), "ACR and lower wastegate excluded without pins");
        check(no.excludedVars.contains("heaterControlEnabled"), "O2 heater state excluded without a heater pin");
        check(no.excludedVars.contains("starterState") && no.excludedVars.contains("startStopState"), "starter and start/stop state excluded without pins");
        check(no.excludedVars.contains("dcIdleTarget") && no.excludedVars.contains("rawIdlePositionSensor"), "DC idle and idle position excluded without hardware");
        check(no.excludedVars.contains("powerValveTarget"), "power valve excluded without its ETB function or sensor");
        check(no.excludedVars.contains("mapVvt_MAP_AT_DIFF") && no.excludedVars.contains("temp_mapVvt_index"), "MAP VVT channels excluded unless the cam mode is Sync by MAP");
        check(no.excludedVars.contains("fuelTankLevel") && no.excludedVars.contains("rawFuelTankLevel"), "fuel level excluded without a fuel level sensor");
        check(no.excludedVars.contains("tracSpeedLeftRightREF") && no.excludedVars.contains("tracSpeedFrontRearREF"), "speed reference channels excluded without VSS or wheel speeds");
        check(no.excludedVars.contains("currentMafCorrection") && no.excludedVars.contains("frequencyMafMeasured"), "MAF correction/frequency excluded without a MAF sensor");
        check(no.excludedVars.contains("sparkDuration1") && no.excludedVars.contains("sparkDuration4"), "spark duration excluded without an MC33810");
        check(no.excludedVars.contains("ISSValue"), "input shaft speed excluded when no sensor is configured");
        check(no.excludedVars.contains("idleStepperTargetPosition"), "stepper idle target excluded when no stepper idle is used");
        check(no.excludedVars.contains("VIRTUAL_OUTPUT_1"), "virtual outputs excluded when Lua is not fitted");

        Map<String, String> on = new HashMap<String, String>(off);
        on.put("misfireDetectionEnabled", "enabled");
        on.put("enableOnboardWideband", "true");
        on.put("enablePitLimiter", "true");
        on.put("sentInputPins1", "PA1");
        on.put("sst1AdcChannel", "Analog Volt 2");
        on.put("disableInternalGearDetector", "Disabled");
        on.put("rotIdleEnabled", "true");
        on.put("useSpooledCurve", "true");
        on.put("ltitEnabled", "true");
        on.put("time_based_corrections", "true");
        on.put("timebasedDrivingSpeedLimitPin", "Digital 2");
        on.put("ignBlend1BlendMode", "true");
        on.put("AFRBlend1BlendMode", "true");
        for (int i = 1; i <= 4; i++) {
            on.put("analogMultiSwitches" + i + "_channel_hwChannel", "Analog Volt 2");
            on.put("timingEdgeCaptureInputPin" + i, "Digital 2");
            on.put("randomFuelMultiplier" + i + "Pin", "Digital 2");
            on.put("randomIgnitionAdder" + i + "Pin", "Digital 2");
        }
        for (int i = 1; i <= 8; i++) {
            on.put("auxAnalogInputs" + i, "Analog Volt 2");
            on.put("mathChannels" + i + "_function", "abs(1)");
        }
        for (int i = 1; i <= 3; i++) on.put("genPurposeRpmLimit" + i + "Pin", "Digital 2");
        on.put("acrPin", "Lowside 2");
        on.put("lowerWastegatePin", "Lowside 2");
        on.put("o2heaterPin", "Lowside 2");
        on.put("starterControlPin", "Lowside 2");
        on.put("starterRelayDisablePin", "Lowside 2");
        on.put("startStopButtonPin", "Digital 2");
        on.put("idlePositionChannel", "Analog Volt 2");
        on.put("etbFunctions1", "Idle Valve");
        on.put("powerValvePositionSensor", "Analog Volt 2");
        on.put("steeringAngle_hwChannel", "Analog Volt 2");
        on.put("fuelLevelSensor", "Analog Volt 2");
        on.put("mc33810_cs1", "PA1");
        on.put("tcuInputSpeedSensorPin", "Digital 2");
        on.put("useStepperIdle", "true");
        on.put("vvtMode1", "Sync by MAP");
        on.put("vehicleSpeedSensorInputPin", "Digital 2");
        on.put("tractionControlEnabled", "true");
        for (int i = 1; i <= 10; i++) on.put("logicOutputs" + i + "_enable", "true");
        ExclusionRules.Result yes = ExclusionRules.evaluate(new FakeTune(on), fields, RULES, new ArrayList<Pattern>(),
                new HashMap<String, String>(), new java.util.HashSet<String>(), new java.util.HashSet<String>());
        check(!yes.excludedVars.contains("misfireRate1") && !yes.excludedVars.contains("cylinderRpm1"), "misfire channels kept when detection is on");
        check(!yes.excludedVars.contains("obwbLambda") && !yes.excludedVars.contains("pit_limiter_active") && !yes.excludedVars.contains("value0"), "onboard wideband, pit limiter and SENT kept when enabled");
        check(!yes.excludedVars.contains("rawSst1Volts") && !yes.excludedVars.contains("clutchSlipRatio") && !yes.excludedVars.contains("detectedGear"), "SST and gear detector kept when their hardware is configured");
        check(!yes.excludedVars.contains("rot_idle_engaged") && !yes.excludedVars.contains("spooledLevel") && !yes.excludedVars.contains("ltitCurrentCorrection"), "rotational idle, spool curve and LTIT kept when enabled");
        check(!yes.excludedVars.contains("time_based_rpm_limit_active") && !yes.excludedVars.contains("tm_bsd_driving_spd_limit_active"), "time-based fields kept when enabled");
        check(!yes.excludedVars.contains("ignBlendOutput1") && !yes.excludedVars.contains("targetAfrBlendOutput1"), "blend tables kept when their blend modes are on");
        check(!yes.excludedVars.contains("analogMultiSwitchPosition1") && !yes.excludedVars.contains("rawAnalogInput1"), "multi-switch and aux analog kept with ADC channels");
        check(!yes.excludedVars.contains("timingEdge1Valid") && !yes.excludedVars.contains("genPurposeRpmLimit1Active"), "timing edges and RPM limit flags kept with pins");
        check(!yes.excludedVars.contains("randomFuelMultiplier1") && !yes.excludedVars.contains("randomIgnitionAdder4"), "random channels kept with pins");
        check(!yes.excludedVars.contains("mathOutputs1") && !yes.excludedVars.contains("logicOutputIgnCut"), "math channels and logic cut flags kept when configured");
        check(!yes.excludedVars.contains("acrActive") && !yes.excludedVars.contains("lwgDutyPct") && !yes.excludedVars.contains("heaterControlEnabled"), "ACR, lower wastegate and O2 heater kept with pins");
        check(!yes.excludedVars.contains("starterState") && !yes.excludedVars.contains("startStopState"), "starter and start/stop kept with pins");
        check(!yes.excludedVars.contains("dcIdleTarget") && !yes.excludedVars.contains("rawIdlePositionSensor") && !yes.excludedVars.contains("powerValveTarget"), "DC idle, idle position and power valve kept when configured");
        check(!yes.excludedVars.contains("mapVvt_MAP_AT_DIFF") && !yes.excludedVars.contains("fuelTankLevel"), "MAP VVT and fuel level kept when configured");
        check(!yes.excludedVars.contains("tracSpeedLeftRightREF"), "speed references kept with a VSS");
        check(!yes.excludedVars.contains("sparkDuration1"), "spark duration kept with an MC33810");
        check(!yes.excludedVars.contains("ISSValue"), "input shaft speed kept when configured");
        check(!yes.excludedVars.contains("idleStepperTargetPosition"), "stepper idle target kept when stepper idle is used");

        ExclusionRules.Result lua = ExclusionRules.evaluate(new FakeTune(off), fields, RULES, new ArrayList<Pattern>(),
                new HashMap<String, String>(), new java.util.HashSet<String>(), new java.util.HashSet<String>(Arrays.asList("lua")));
        check(!lua.excludedVars.contains("VIRTUAL_OUTPUT_1") && !lua.excludedVars.contains("VIRTUAL_OUTPUT_16"), "virtual outputs kept when Lua is fitted");
    }

    static void featureRuleIgnoresMissingSetting(List<String[]> fields) {
        System.out.println("missing setting never excludes:");
        Map<String, String> t = new HashMap<>();
        t.put("cylindersCount", "4.0");
        t.put("camInputs1", "B11 - CMP/DIN6");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);
        check(!r.excludedVars.contains("cc_engaged"), "cruise fields kept when its setting is absent");
        check(!r.excludedVars.contains("freqDCSensor1Frequency"), "freqDC kept when its pin setting is absent");
        check(!r.excludedVars.contains("boostStatus_output"), "boost fields kept when its setting is absent");
        check(!r.excludedVars.contains("cel_batv"), "CEL kept when its checks are absent from the tune");
        check(!r.excludedVars.contains("performanceEighthMile"), "performance fields kept when its setting is absent");
        check(!r.excludedVars.contains("canAnalogInputs1"), "CAN analog kept when its CAN ID setting is absent");
        check(!r.excludedVars.contains("m_requested_pump"), "HPFP kept when the lobe settings are absent");
        check(!r.excludedVars.contains("hondak_batLightIsOn"), "Honda K kept when its setting is absent");
        check(!r.excludedVars.contains("hellaOpsTDiagnostics"), "Hella OPS+T kept when its pin setting is absent");
        check(!r.excludedVars.contains("isPlantValid"), "boost-owned is... fields kept when their setting is absent");
        check(!r.excludedVars.contains("isLaunchCondition"), "launch is... fields kept when their setting is absent");
        check(!r.excludedVars.contains("isVvlCondition"), "VVL kept when its setting is absent");
        check(!r.excludedVars.contains("isTorqueReductionTriggerPinValid"), "torque reduction kept when its setting is absent");
        check(!r.excludedVars.contains("lastCanFrameData0"), "CAN match diagnostics kept when its setting is absent");
        check(r.excludedVars.contains("gps_speed"), "GPS excluded when no GPS source is configured");
        check(r.excludedVars.contains("gppwmOutput1"), "GPPWM excluded when its pin setting is absent");
        check(r.excludedVars.contains("oilTemp") && r.excludedVars.contains("TPS2Value"), "sensor fields excluded when their input setting is absent");
    }

    static void tuneScenarioFourCylinderOneCam(List<String[]> fields) {
        Map<String, String> t = new HashMap<>();
        t.put("cylindersCount", "4.0");
        t.put("camInputs1", "B11 - CMP/DIN6");
        t.put("camInputs2", "NONE");
        t.put("camInputs3", "NONE");
        t.put("camInputs4", "NONE");
        t.put("vvtMode1", "Single Tooth");
        t.put("vvtMode2", "Inactive");
        t.put("acSwitch", "NONE");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);

        System.out.println("4-cyl, 1 cam, no A/C:");
        check(r.cylinders == 4, "cylinders read as 4");
        check(Arrays.equals(r.camInUse, new boolean[]{false, true, false, false, false}), "only cam 1 in use");
        check(!r.acInUse, "A/C off");
        check(r.excludedVars.size() == 491, "excludes 491 fields (got " + r.excludedVars.size() + ")");
        check(r.excludedVars.contains("gppwmOutput1") && r.excludedVars.contains("gppwmSwitch4"), "all GPPWM channels excluded with no pins assigned");
        check(r.excludedVars.contains("gps_speed") && r.excludedVars.contains("gps_latitude"), "GPS fields excluded");
        check(!r.excludedVars.contains("injections4") && r.excludedVars.contains("injections5"), "injections cut at the cylinder count");
        check(!r.excludedVars.contains("injDipHealth4") && r.excludedVars.contains("injDipHealth5"), "injector dip health cut at the cylinder count");
        check(!r.excludedVars.contains("injDipVolts4") && r.excludedVars.contains("injDipVolts5"), "injector dip volts cut at the cylinder count");
        check(r.excludedVars.contains("coilState5") && r.excludedVars.contains("coilState12"), "coil 5-12 excluded");
        check(!r.excludedVars.contains("coilState4"), "coil 4 kept");
        check(r.excludedVars.contains("vvtStatus2_pTerm") && r.excludedVars.contains("vvtStatus4_error"), "VVT 2-4 status excluded");
        check(!r.excludedVars.contains("vvtStatus1_pTerm"), "VVT 1 status kept");
        check(r.excludedVars.contains("vvtPositionB1E") && r.excludedVars.contains("vvtPositionB2I"), "unused VVT positions excluded");
        check(!r.excludedVars.contains("vvtPositionB1I"), "used VVT position kept");
        check(r.excludedVars.contains("acPressure") && r.excludedVars.contains("rawAcPressure"), "A/C fields excluded");
    }

    static void tuneScenarioEightCylinderThreeCamsWithAc(List<String[]> fields) {
        Map<String, String> t = new HashMap<>();
        t.put("cylindersCount", "8");
        t.put("camInputs1", "B11 - CMP/DIN6");
        t.put("camInputs2", "B12 - CMP/DIN7");
        t.put("camInputs3", "B13 - CMP/DIN8");
        t.put("camInputs4", "NONE");
        t.put("vvtMode1", "Single Tooth");
        t.put("vvtMode2", "Single Tooth");
        t.put("acSwitch", "B14 - A/C button");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);

        System.out.println("8-cyl, cams 1-3, A/C on:");
        check(!r.excludedVars.contains("coilState8"), "coil 8 kept");
        check(r.excludedVars.contains("coilState9") && r.excludedVars.contains("injectorState12"), "coil/injector 9-12 excluded");
        check(r.excludedVars.contains("cylinderRpm9"), "cylinder RPM 9 excluded");
        check(!r.excludedVars.contains("vvtStatus3_pTerm"), "VVT 3 kept");
        check(r.excludedVars.contains("vvtStatus4_pTerm"), "VVT 4 excluded");
        check(!r.excludedVars.contains("vvtPositionB2I"), "bank 2 intake position kept (cam 3)");
        check(r.excludedVars.contains("vvtPositionB2E"), "bank 2 exhaust position excluded (cam 4)");
        check(!r.excludedVars.contains("acPressure"), "A/C fields kept when A/C is configured");
    }

    static void tuneScenarioMissingParameters(List<String[]> fields) {
        Map<String, String> t = new HashMap<>();
        t.put("cylindersCount", "2");
        System.out.println("missing parameters:");
        ExclusionRules.Result r = ExclusionRules.evaluate(new FakeTune(t), fields, RULES);
        check(r.cylinders == 2, "cylinder count still read");
        check(r.excludedVars.contains("vvtStatus1_pTerm"), "no cams configured: VVT excluded, no crash");
        check(r.excludedVars.contains("coilState3") && !r.excludedVars.contains("coilState2"), "per-cylinder cut at 2");
    }

    static void writerKeyAndValueEscaping() {
        System.out.println("escaping:");
        check(ProjectProfileWriter.keyFor("TEST PROFILE").equals("disabledLogFields.TEST\\ PROFILE"), "key escapes spaces");
        check(ProjectProfileWriter.valueFor(Arrays.asList("Accel: Lateral", "AC enabled")).equals("Accel\\: Lateral|AC enabled"),
                "value escapes colons and joins with |");
    }

    static void writerReplacesLineInPlace() throws Exception {
        System.out.println("writer, replace in place:");
        String original = "datalogProfiles=|Analog test|TEST PROFILE|\n"
                + "disabledLogFields.TEST\\ PROFILE=old|stuff\n"
                + "selectedDatalogProfiles=TEST PROFILE\n"
                + "other=keep me\n";
        Path dir = Files.createTempDirectory("lpt");
        Path props = dir.resolve("project.properties");
        Files.write(props, original.getBytes(StandardCharsets.ISO_8859_1));

        check("TEST PROFILE".equals(ProjectProfileWriter.selectedProfile(props)), "selectedProfile reads TEST PROFILE");
        Path backup = ProjectProfileWriter.write(props, "TEST PROFILE", Arrays.asList("AC enabled", "Accel: Lateral"));

        String after = new String(Files.readAllBytes(props), StandardCharsets.ISO_8859_1);
        String expected = "datalogProfiles=|Analog test|TEST PROFILE|\n"
                + "disabledLogFields.TEST\\ PROFILE=AC enabled|Accel\\: Lateral\n"
                + "selectedDatalogProfiles=TEST PROFILE\n"
                + "other=keep me\n";
        check(after.equals(expected), "only the profile line changed");
        check(new String(Files.readAllBytes(backup), StandardCharsets.ISO_8859_1).equals(original), "backup is the original");
    }

    static void writerAppendsWhenMissing() throws Exception {
        System.out.println("writer, append when missing:");
        Path dir = Files.createTempDirectory("lpt");
        Path props = dir.resolve("project.properties");
        Files.write(props, "a=1\nb=2\n".getBytes(StandardCharsets.ISO_8859_1));
        ProjectProfileWriter.write(props, "NEW", Arrays.asList("X"));
        String after = new String(Files.readAllBytes(props), StandardCharsets.ISO_8859_1);
        check(after.equals("a=1\nb=2\ndisabledLogFields.NEW=X\n"), "key appended before the trailing newline");
    }

    static void writerKeepsCrLf() throws Exception {
        System.out.println("writer, CRLF:");
        Path dir = Files.createTempDirectory("lpt");
        Path props = dir.resolve("project.properties");
        Files.write(props, "a=1\r\ndisabledLogFields.P=old\r\nb=2\r\n".getBytes(StandardCharsets.ISO_8859_1));
        ProjectProfileWriter.write(props, "P", Arrays.asList("Y"));
        String after = new String(Files.readAllBytes(props), StandardCharsets.ISO_8859_1);
        check(after.equals("a=1\r\ndisabledLogFields.P=Y\r\nb=2\r\n"), "CRLF endings preserved");
    }

    static void pendingFileFormat() throws Exception {
        System.out.println("pending file for apply_log_profile.ps1:");
        Path dir = Files.createTempDirectory("lpt");
        Path pending = ProjectProfileWriter.writePending(dir, "TEST PROFILE", Arrays.asList("AC enabled", "Accel: Lateral"));
        String text = new String(Files.readAllBytes(pending), StandardCharsets.ISO_8859_1);
        check(text.equals("TEST PROFILE\nAC enabled|Accel\\: Lateral\n"), "two lines: profile, then escaped value");
        check(pending.getFileName().toString().equals(ProjectProfileWriter.PENDING_FILE), "file name matches the script");
    }

    static void realProjectFile(Path real) throws Exception {
        System.out.println("real project file (copy only): " + real);
        Path dir = Files.createTempDirectory("lpt");
        Path copy = dir.resolve("project.properties");
        Files.copy(real, copy);
        List<String> before = Files.readAllLines(real, StandardCharsets.ISO_8859_1);
        check("TEST PROFILE".equals(ProjectProfileWriter.selectedProfile(copy)), "selected profile is TEST PROFILE");
        ProjectProfileWriter.write(copy, "TEST PROFILE", Arrays.asList("AC enabled"));
        List<String> after = Files.readAllLines(copy, StandardCharsets.ISO_8859_1);
        check(before.size() == after.size(), "same number of lines (" + after.size() + ")");
        int changed = 0;
        for (int i = 0; i < before.size() && i < after.size(); i++) {
            if (!before.get(i).equals(after.get(i))) {
                changed++;
            }
        }
        check(changed == 1, "exactly one line changed (got " + changed + ")");
    }

    static final class FakeTune implements ExclusionRules.Tune {
        private final Map<String, String> values;

        FakeTune(Map<String, String> values) {
            this.values = values;
        }

        @Override public boolean has(String parameter) { return values.containsKey(parameter); }

        @Override public String text(String parameter) {
            String v = values.get(parameter);
            if (v == null) throw new IllegalStateException("Controller Parameter not found: " + parameter);
            return v;
        }

        @Override public double number(String parameter) {
            String v = values.get(parameter);
            if (v == null) throw new IllegalStateException("Controller Parameter not found: " + parameter);
            return Double.parseDouble(v);
        }
    }

    static List<String[]> readFields(Path tsv) throws Exception {
        List<String[]> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new java.io.FileInputStream(tsv.toFile()), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] parts = line.split("\t", 2);
                if (parts.length == 2) out.add(parts);
            }
        }
        return out;
    }

    static void check(boolean ok, String what) {
        if (ok) {
            passed++;
            System.out.println("  PASS  " + what);
        } else {
            failed++;
            System.out.println("  FAIL  " + what);
        }
    }
}
