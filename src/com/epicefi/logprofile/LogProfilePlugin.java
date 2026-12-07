package com.epicefi.logprofile;

import com.efiAnalytics.plugin.ApplicationPlugin;
import com.efiAnalytics.plugin.ecu.ControllerAccess;
import com.efiAnalytics.plugin.ecu.ControllerParameter;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/** TunerStudio tab: builds the data-log exclusion list from the open tune and writes it to the project. */
public class LogProfilePlugin implements ApplicationPlugin {
    private static final File SETTINGS = new File(System.getProperty("user.home"), ".epicefi_log_profile.properties");

    private ControllerAccess access;
    private JPanel panel;
    private JLabel summary;
    private JTextArea listing;
    private JTextField projectField;
    private JComboBox<String> profileSelect;
    private JLabel projectLabel;
    private List<String[]> fields = new ArrayList<>();
    private List<ExclusionRules.FeatureRule> rules = new ArrayList<>();
    private List<Pattern> debugPatterns = new ArrayList<>();
    private JCheckBox excludeDebug;
    private JCheckBox excludeReview;
    private JCheckBox megaEpicFitted;
    private JCheckBox luaInUse;
    private java.util.Map<String, String> fieldClasses = new java.util.HashMap<>();
    private ExclusionRules.Result lastResult;

    @Override public String getIdName() { return "epicefi_log_profile"; }
    @Override public int getPluginType() { return PERSISTENT_DIALOG_PANEL; }
    @Override public String getDisplayName() { return "epicEFi log field auto-selector"; }
    @Override public String getDescription() { return "Builds a data-log exclusion list from the current tune."; }
    @Override public String getAuthor() { return "tmbryhn"; }
    @Override public String getVersion() { return "0.3"; }
    @Override public String getHelpUrl() { return ""; }
    @Override public double getRequiredPluginSpec() { return PLUGIN_API_VERSION; }
    @Override public boolean isMenuEnabled() { return true; }
    @Override public boolean displayPlugin(String name) { return true; }

    @Override
    public void initialize(ControllerAccess controllerAccess) {
        this.access = controllerAccess;
        this.fields = loadFields(getClass().getResourceAsStream("/logfields.tsv"));
        try {
            this.rules = ExclusionRules.loadRules(getClass().getResourceAsStream("/feature_rules.tsv"));
        } catch (java.io.IOException e) {
            this.rules = new ArrayList<>();
        }
        try {
            this.debugPatterns = ExclusionRules.loadDebugPatterns(getClass().getResourceAsStream("/debug_fields.txt"));
        } catch (java.io.IOException e) {
            this.debugPatterns = new ArrayList<>();
        }
        try {
            this.fieldClasses = ExclusionRules.loadFieldClasses(getClass().getResourceAsStream("/field_classes.tsv"));
        } catch (java.io.IOException e) {
            this.fieldClasses = new java.util.HashMap<>();
        }
    }

    @Override
    public JComponent getPluginPanel() {
        if (panel != null) {
            return panel;
        }
        panel = new JPanel(new BorderLayout(8, 8));

        projectField = new JTextField(loadSetting("projectCfgDir"), 14);

        JButton generate = new JButton("Generate field exclusion list");
        JButton apply = new JButton("Apply to profile");
        generate.addActionListener(e -> refresh());
        apply.addActionListener(e -> writeToProject());
        excludeDebug = new JCheckBox("Exclude debugging fields", !"false".equals(loadSetting("excludeDebug")));
        excludeDebug.setToolTipText("Firmware and bench internals: the DEBUG class in field_classes.tsv, plus debug_fields.txt");
        excludeDebug.addActionListener(e -> {
            saveSetting("excludeDebug", Boolean.toString(excludeDebug.isSelected()));
            if (lastResult != null) {
                refresh();
            }
        });
        excludeReview = new JCheckBox("Exclude unreviewed fields", !"false".equals(loadSetting("excludeReview")));
        excludeReview.setToolTipText("Fields not yet placed in a class (the REVIEW class in field_classes.tsv)");
        excludeReview.addActionListener(e -> {
            saveSetting("excludeReview", Boolean.toString(excludeReview.isSelected()));
            if (lastResult != null) {
                refresh();
            }
        });
        megaEpicFitted = new JCheckBox("MEGA_EPIC_ fitted", "true".equals(loadSetting("megaEpicFitted")));
        megaEpicFitted.setToolTipText("Keep the MEGA_EPIC_ expander channels in the log");
        megaEpicFitted.addActionListener(e -> {
            saveSetting("megaEpicFitted", Boolean.toString(megaEpicFitted.isSelected()));
            if (lastResult != null) {
                refresh();
            }
        });
        luaInUse = new JCheckBox("LUA script in use", "true".equals(loadSetting("luaInUse")));
        luaInUse.setToolTipText("Keep the Lua channels in the log");
        luaInUse.addActionListener(e -> {
            saveSetting("luaInUse", Boolean.toString(luaInUse.isSelected()));
            if (lastResult != null) {
                refresh();
            }
        });
        JPanel buttons = new JPanel(new GridLayout(0, 1, 0, 0));
        buttons.add(generate);
        buttons.add(apply);
        JPanel buttonsWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        buttonsWrap.add(buttons);
        JPanel checks = new JPanel(new GridLayout(0, 1, 2, 2));
        checks.add(excludeDebug);
        checks.add(excludeReview);
        checks.add(megaEpicFitted);
        checks.add(luaInUse);

        profileSelect = new JComboBox<String>();
        profileSelect.setPrototypeDisplayValue("XXXXXXXXXXXXXXXXXXXXXXXX");
        JButton addProfile = new JButton("Add");
        JButton deleteProfile = new JButton("Delete");
        JButton browse = new JButton("...");
        browse.setToolTipText("Select projectCfg folder manually");
        addProfile.addActionListener(e -> onAddProfile());
        deleteProfile.addActionListener(e -> onDeleteProfile());
        browse.addActionListener(e -> chooseProjectFolder());
        projectLabel = new JLabel("Project: (auto)");
        projectLabel.setForeground(new java.awt.Color(180, 0, 0));
        projectLabel.setFont(projectLabel.getFont().deriveFont(java.awt.Font.BOLD, projectLabel.getFont().getSize2D() + 1f));
        JPanel projectRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        projectRow.add(projectLabel);
        projectRow.add(browse);
        JPanel profileRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        profileRow.add(new JLabel("Data log profile:"));
        profileRow.add(profileSelect);
        profileRow.add(addProfile);
        profileRow.add(deleteProfile);

        summary = new JLabel("Press Generate to read the current tune.");
        listing = new JTextArea();
        listing.setEditable(false);
        listing.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JTextArea procedure = new JTextArea(
                "1. Select data log profile\n"
                        + "2. Click Generate field exclusion list\n"
                        + "3. Click Apply to profile\n"
                        + "4. Close TunerStudio (auto-applies on close)\n"
                        + "5. Start TunerStudio");
        procedure.setEditable(false);
        procedure.setOpaque(false);
        procedure.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        procedure.setLineWrap(true);
        procedure.setWrapStyleWord(true);
        procedure.setMaximumSize(new Dimension(320, 150));

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        procedure.setAlignmentX(Component.LEFT_ALIGNMENT);
        profileRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttonsWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
        checks.setAlignmentX(Component.LEFT_ALIGNMENT);
        summary.setAlignmentX(Component.LEFT_ALIGNMENT);
        projectRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        left.add(procedure);
        left.add(Box.createVerticalStrut(10));
        left.add(projectRow);
        left.add(Box.createVerticalStrut(4));
        left.add(profileRow);
        left.add(Box.createVerticalStrut(4));
        left.add(buttonsWrap);
        left.add(Box.createVerticalStrut(6));
        left.add(checks);
        left.add(Box.createVerticalStrut(6));
        left.add(summary);
        left.add(Box.createVerticalGlue());
        left.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        JScrollPane listingScroll = new JScrollPane(listing);
        listingScroll.setPreferredSize(new Dimension(520, 400));
        panel.add(left, BorderLayout.WEST);
        panel.add(listingScroll, BorderLayout.CENTER);
        autoDetectProjectCfg();
        refreshProfileName();
        return panel;
    }

    @Override
    public void close() {
        panel = null;
    }

    private void chooseProjectFolder() {
        JFileChooser chooser = new JFileChooser(projectField.getText().isEmpty() ? null : projectField.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Select the project's projectCfg folder");
        if (chooser.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
            projectField.setText(chooser.getSelectedFile().getAbsolutePath());
            saveSetting("projectCfgDir", projectField.getText());
            saveSetting("projectCfgManual", "false");
            if (projectLabel != null) {
                java.io.File parent = chooser.getSelectedFile().getParentFile();
                projectLabel.setText("Project: " + (parent == null ? chooser.getSelectedFile().getName() : parent.getName()));
            }
            refreshProfileName();
        }
    }

    private void generate() {
        refresh();
        if (lastResult != null) {
            writeToProject();
        }
    }

    private void refresh() {
        try {
            String config = configName();
            ExclusionRules.Tune tune = new TuneAdapter(config);
            boolean debugOn = excludeDebug != null && excludeDebug.isSelected();
            boolean reviewOn = excludeReview != null && excludeReview.isSelected();
            List<Pattern> active = debugOn ? debugPatterns : new ArrayList<Pattern>();
            java.util.Set<String> classes = new java.util.HashSet<>();
            if (debugOn) classes.add("DEBUG");
            if (reviewOn) classes.add("REVIEW");
            java.util.Set<String> fitted = new java.util.HashSet<>();
            if (megaEpicFitted != null && megaEpicFitted.isSelected()) fitted.add("mega_epic");
            if (luaInUse != null && luaInUse.isSelected()) fitted.add("lua");
            lastResult = ExclusionRules.evaluate(tune, fields, rules, active, fieldClasses, classes, fitted);
            summary.setText("Excluding " + lastResult.excludedVars.size() + " of " + lastResult.totalFields + " fields");
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < lastResult.excludedLabels.size(); i++) {
                text.append(lastResult.excludedLabels.get(i))
                        .append("   (").append(lastResult.excludedReasons.get(i)).append(")\n");
            }
            listing.setText(text.toString());
            listing.setCaretPosition(0);
            refreshProfileName();
        } catch (Exception ex) {
            summary.setText("Could not read tune. Details are in the box below; select and copy them.");
            listing.setText("Error: " + ex.getMessage() + "\n\n" + diagnose());
            listing.setCaretPosition(0);
        }
    }

    private static byte[] readAllBytes(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private void ensureApplyScript(Path props) {
        try {
            Path bat = props.getParent().resolve("apply_log_profile.bat");
            java.io.InputStream in = getClass().getResourceAsStream("/apply_log_profile.bat");
            if (in == null) {
                return;
            }
            try {
                byte[] bytes = readAllBytes(in);
                boolean same = java.nio.file.Files.exists(bat) && java.util.Arrays.equals(bytes, java.nio.file.Files.readAllBytes(bat));
                if (!same) {
                    java.nio.file.Files.write(bat, bytes);
                }
            } finally {
                in.close();
            }
        } catch (Exception ignored) {
            // best effort; user can copy the bat manually
        }
    }

    private void launchApplyScript(Path props) {
        try {
            ensureApplyScript(props);
            Path bat = props.getParent().resolve("apply_log_profile.bat");
            if (!java.nio.file.Files.exists(bat)) {
                bat = props.getParent().getParent().resolve("apply_log_profile.bat");
            }
            if (!java.nio.file.Files.exists(bat)) {
                summary.setText("Saved, but apply_log_profile.bat not found. Run it manually.");
                return;
            }
            String dir = bat.getParent().toFile().getAbsolutePath();
            ProcessBuilder pb = new ProcessBuilder("cmd.exe", "/c", "start", "epicEFI apply profile", "/D", dir, "apply_log_profile.bat", "--wait");
            pb.directory(bat.getParent().toFile());
            pb.start();
        } catch (Exception ex) {
            summary.setText("Saved, but auto-apply failed: " + ex.getMessage());
        }
    }

    private void writeToProject() {
        if (lastResult == null) {
            summary.setText("Generate the exclusion list first.");
            return;
        }
        Path props = propertiesPath();
        if (props == null) {
            summary.setText("Set the project's projectCfg folder first.");
            return;
        }
        String profile = profileSelect == null ? "" : String.valueOf(profileSelect.getSelectedItem()).trim();
        if (profile.isEmpty() || "null".equals(profile)) {
            summary.setText("Select a data log profile first.");
            return;
        }
        String projectName = "(unknown)";
        try {
            java.nio.file.Path p = java.nio.file.Paths.get(projectField.getText().trim());
            java.nio.file.Path parent = p.getParent();
            projectName = parent == null ? p.getFileName().toString() : parent.getFileName().toString();
        } catch (Exception ignored) { }
        int choice = JOptionPane.showConfirmDialog(panel,
                "Apply " + lastResult.excludedLabels.size() + " excluded fields to profile \"" + profile + "\"?\nProject: " + projectName,
                "Apply to profile", JOptionPane.OK_CANCEL_OPTION, JOptionPane.INFORMATION_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            ProjectProfileWriter.writePending(props.getParent(), profile, lastResult.excludedLabels);
            launchApplyScript(props);
        } catch (Exception ex) {
            summary.setText("Save failed: " + ex.getMessage());
        }
    }

    private void refreshProfileName() {
        if (profileSelect == null) {
            return;
        }
        Path props = propertiesPath();
        String selected = (String) profileSelect.getSelectedItem();
        profileSelect.removeAllItems();
        if (props == null) {
            return;
        }
        try {
            java.util.List<String> profiles = ProjectProfileWriter.profiles(props);
            if (profiles.isEmpty()) {
                profiles = new java.util.ArrayList<String>();
                profiles.add("Custom");
            }
            String current = ProjectProfileWriter.selectedProfile(props);
            String wanted = (selected != null && !selected.isEmpty() && !"null".equals(selected)) ? selected : current;
            for (String p : profiles) {
                profileSelect.addItem(p);
            }
            if (wanted != null && !wanted.isEmpty()) {
                profileSelect.setSelectedItem(wanted);
            }
            if (profileSelect.getSelectedItem() == null && profileSelect.getItemCount() > 0) {
                profileSelect.setSelectedIndex(0);
            }
        } catch (Exception ignored) {
            profileSelect.addItem("Custom");
        }
    }

    private void onAddProfile() {
        Path props = propertiesPath();
        if (props == null) { summary.setText("Set the project's projectCfg folder first."); return; }
        String name = JOptionPane.showInputDialog(panel, "New data log profile name:", "Custom");
        if (name == null) return;
        name = name.trim();
        if (name.isEmpty()) return;
        try {
            ProjectProfileWriter.addProfile(props, name);
            refreshProfileName();
            profileSelect.setSelectedItem(name);
        } catch (Exception ex) {
            summary.setText("Could not add profile: " + ex.getMessage());
        }
    }

    private void autoDetectProjectCfg() {
        // Prefer TunerStudio's most recently opened project.
        try {
            java.io.File tsProps = new java.io.File(System.getProperty("user.home"), ".efiAnalytics/tsUser.properties");
            if (tsProps.isFile()) {
                java.util.Properties p = new java.util.Properties();
                java.io.FileInputStream fis = new java.io.FileInputStream(tsProps);
                try { p.load(fis); } finally { fis.close(); }
                for (int i = 0; i <= 10; i++) {
                    String recent = p.getProperty("recentlyOpenedProject_" + i, "");
                    if (recent == null) continue;
                    recent = recent.trim();
                    if (recent.isEmpty()) continue;
                    java.io.File cfg = new java.io.File(recent, "projectCfg");
                    java.io.File props = new java.io.File(cfg, "project.properties");
                    if (props.isFile()) {
                        String path = cfg.getAbsolutePath();
                        projectField.setText(path);
                        saveSetting("projectCfgDir", path);
                        if (projectLabel != null) {
                            String name = cfg.getParentFile() == null ? path : cfg.getParentFile().getName();
                            projectLabel.setText("Project: " + name);
                        }
                        return;
                    }
                }
            }
        } catch (Exception ignored) {
            // fall through
        }
        String current = projectField == null ? "" : projectField.getText().trim();
        if (!current.isEmpty()) {
            java.io.File props = new java.io.File(current, "project.properties");
            if (props.isFile()) {
                if (projectLabel != null) {
                    java.io.File f = new java.io.File(current);
                    String name = f.getParentFile() == null ? current : f.getParentFile().getName();
                    projectLabel.setText("Project: " + name);
                }
                return;
            }
        }
        if (projectLabel != null) {
            projectLabel.setText("Project: not detected (use ...)");
        }
    }

    private void onDeleteProfile() {
        Path props = propertiesPath();
        if (props == null) { summary.setText("Set the project's projectCfg folder first."); return; }
        String selected = profileSelect == null ? "" : String.valueOf(profileSelect.getSelectedItem()).trim();
        if (selected.isEmpty() || "null".equals(selected)) { summary.setText("Select a data log profile first."); return; }
        int choice = JOptionPane.showConfirmDialog(panel, "Delete data log profile \"" + selected + "\"?", "Delete profile", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;
        try {
            ProjectProfileWriter.deleteProfile(props, selected);
            refreshProfileName();
        } catch (Exception ex) {
            summary.setText("Could not delete profile: " + ex.getMessage());
        }
    }

    private String profileName(Path props) {
        try {
            return ProjectProfileWriter.selectedProfile(props);
        } catch (Exception e) {
            return "";
        }
    }

    private Path propertiesPath() {
        String dir = projectField == null ? "" : projectField.getText().trim();
        if (dir.isEmpty()) {
            return null;
        }
        Path p = Paths.get(dir, "project.properties");
        return p.toFile().isFile() ? p : null;
    }

    private void copyToClipboard() {
        if (lastResult == null) {
            summary.setText("Refresh first, then copy.");
            return;
        }
        String line = ProjectProfileWriter.valueFor(lastResult.excludedLabels);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(line), null);
        summary.setText("Copied the exclusion list.");
    }

    private String diagnose() {
        try {
            String[] configs = access.getEcuConfigurationNames();
            String config = configs == null || configs.length == 0 ? "" : configs[0];
            String[] names = access.getControllerParameterServer().getParameterNames(config);
            return "configs=" + Arrays.toString(configs) + " params=" + names.length;
        } catch (Exception e) {
            return "diagnose failed: " + e.getMessage();
        }
    }

    private String camsInUse(boolean[] inUse) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 1; i <= 4; i++) {
            if (inUse[i]) {
                if (sb.length() > 1) sb.append(',');
                sb.append(i);
            }
        }
        return sb.append(']').toString();
    }

    private String configName() {
        String[] names = access.getEcuConfigurationNames();
        if (names == null || names.length == 0) {
            throw new IllegalStateException("no ECU configuration open");
        }
        return names[0];
    }

    /** Reads parameters through TunerStudio; parameters a configuration lacks are reported as absent. */
    private final class TuneAdapter implements ExclusionRules.Tune {
        private final String config;
        private final List<String> known;

        TuneAdapter(String config) throws Exception {
            this.config = config;
            this.known = Arrays.asList(access.getControllerParameterServer().getParameterNames(config));
        }

        @Override
        public boolean has(String parameter) {
            return known.contains(parameter);
        }

        @Override
        public String text(String parameter) {
            try {
                ControllerParameter p = access.getControllerParameterServer().getControllerParameter(config, parameter);
                if (ControllerParameter.PARAM_CLASS_ARRAY.equals(p.getParamClass())) {
                    return arrayText(p.getArrayValues());
                }
                return p.getStringValue();
            } catch (Exception e) {
                throw new IllegalStateException(parameter + ": " + e.getMessage(), e);
            }
        }

        @Override
        public double number(String parameter) {
            try {
                ControllerParameter p = access.getControllerParameterServer().getControllerParameter(config, parameter);
                return p.getScalarValue();
            } catch (Exception e) {
                throw new IllegalStateException(parameter + ": " + e.getMessage(), e);
            }
        }

        private String arrayText(double[][] values) {
            if (values == null) return "";
            StringBuilder sb = new StringBuilder();
            for (int r = 0; r < values.length; r++) {
                double[] row = values[r];
                if (row == null) continue;
                for (int c = 0; c < row.length; c++) {
                    if (sb.length() > 0) sb.append(' ');
                    double v = row[c];
                    if (v == Math.rint(v)) sb.append((long) v);
                    else sb.append(v);
                }
            }
            return sb.toString();
        }
    }

    private static String loadSetting(String key) {
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(SETTINGS)) {
            p.load(in);
        } catch (Exception e) {
            return "";
        }
        return p.getProperty(key, "");
    }

    private static void saveSetting(String key, String value) {
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(SETTINGS)) {
            p.load(in);
        } catch (Exception e) {
            // first run: no settings file yet
        }
        p.setProperty(key, value);
        try (FileOutputStream out = new FileOutputStream(SETTINGS)) {
            p.store(out, "epicEFi log field auto-selector settings");
        } catch (Exception e) {
            // settings are optional; the field still works for this session
        }
    }

    private static List<String[]> loadFields(java.io.InputStream stream) {
        List<String[]> out = new ArrayList<>();
        if (stream == null) {
            return out;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] parts = line.split("\t", 2);
                if (parts.length == 2) out.add(parts);
            }
        } catch (Exception e) {
            // empty list: refresh reports zero fields
        }
        return out;
    }
}
