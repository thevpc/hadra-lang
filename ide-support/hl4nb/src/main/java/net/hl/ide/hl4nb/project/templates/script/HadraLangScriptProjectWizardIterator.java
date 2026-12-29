package net.hl.ide.hl4nb.project.templates.script;

import java.awt.Component;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.swing.JComponent;
import javax.swing.event.ChangeListener;
import net.hl.ide.hl4nb.project.HLSourcesImpl;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.api.templates.TemplateRegistration;
import org.netbeans.spi.project.ui.support.ProjectChooser;
import org.netbeans.spi.project.ui.templates.support.Templates;
import org.openide.WizardDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Exceptions;
import org.openide.util.NbBundle;
import org.openide.util.NbBundle.Messages;

@TemplateRegistration(
        folder = "Project/Hadra",
        displayName = "#HadraLangScriptProject_displayName",
        description = "HadraLangScriptProjectDescription.html",
        iconBase = "net/hl/ide/hl4nb/project/templates/script/HadraLangScriptProject.png",
        content = "HadraLangScriptProjectProject.zip")
@Messages("HadraLangScriptProject_displayName=Hadra Maven Application")
public class HadraLangScriptProjectWizardIterator implements WizardDescriptor.InstantiatingIterator<WizardDescriptor> {

    private int index;
    private WizardDescriptor.Panel<WizardDescriptor>[] panels;
    private WizardDescriptor wiz;

    public HadraLangScriptProjectWizardIterator() {
    }

    public static HadraLangScriptProjectWizardIterator createIterator() {
        return new HadraLangScriptProjectWizardIterator();
    }

    @SuppressWarnings("unchecked")
    private WizardDescriptor.Panel<WizardDescriptor>[] createPanels() {
        return new WizardDescriptor.Panel[]{
            new HadraLangScriptProjectWizardPanel()
        };
    }

    private String[] createSteps() {
        return new String[]{
            NbBundle.getMessage(HadraLangScriptProjectWizardIterator.class, "LBL_CreateProjectStep")
        };
    }

    @Override
    public Set<FileObject> instantiate() throws IOException {
        Set<FileObject> resultSet = new LinkedHashSet<>();
        Object property = wiz.getProperty("projdir");
        if (!(property instanceof File)) {
            throw new IOException("Project folder was not selected");
        }
        File dirF = FileUtil.normalizeFile((File) property);
        dirF.mkdirs();

        FileObject template = Templates.getTemplate(wiz);
        FileObject dir = FileUtil.toFileObject(dirF);
        if (template == null || dir == null) {
            throw new IOException("Project template or destination folder is unavailable");
        }
        unZipFile(template.getInputStream(), dir);

        resultSet.add(dir);
        Enumeration<? extends FileObject> e = dir.getFolders(true);
        while (e.hasMoreElements()) {
            FileObject subfolder = e.nextElement();
            if (ProjectManager.getDefault().isProject(subfolder)) {
                resultSet.add(subfolder);
            }
        }

        File parent = dirF.getParentFile();
        if (parent != null && parent.exists()) {
            ProjectChooser.setProjectsFolder(parent);
        }
        return resultSet;
    }

    @Override
    public void initialize(WizardDescriptor wiz) {
        this.wiz = wiz;
        index = 0;
        panels = createPanels();
        String[] steps = createSteps();
        for (int i = 0; i < panels.length; i++) {
            Component c = panels[i].getComponent();
            if (steps[i] == null) {
                steps[i] = c.getName();
            }
            if (c instanceof JComponent) {
                JComponent jc = (JComponent) c;
                jc.putClientProperty("WizardPanel_contentSelectedIndex", Integer.valueOf(i));
                jc.putClientProperty("WizardPanel_contentData", steps);
            }
        }
    }

    @Override
    public void uninitialize(WizardDescriptor wiz) {
        if (wiz != null) {
            wiz.putProperty("projdir", null);
            wiz.putProperty("name", null);
            wiz.putProperty("groupId", null);
            wiz.putProperty("version", null);
        }
        this.wiz = null;
        panels = null;
    }

    @Override
    public String name() {
        return MessageFormat.format("{0} of {1}",
                new Object[]{Integer.valueOf(index + 1), Integer.valueOf(panels.length)});
    }

    @Override
    public boolean hasNext() {
        return index < panels.length - 1;
    }

    @Override
    public boolean hasPrevious() {
        return index > 0;
    }

    @Override
    public void nextPanel() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        index++;
    }

    @Override
    public void previousPanel() {
        if (!hasPrevious()) {
            throw new NoSuchElementException();
        }
        index--;
    }

    @Override
    public WizardDescriptor.Panel<WizardDescriptor> current() {
        return panels[index];
    }

    @Override
    public final void addChangeListener(ChangeListener l) {
    }

    @Override
    public final void removeChangeListener(ChangeListener l) {
    }

    private void unZipFile(InputStream source, FileObject projectRoot) throws IOException {
        try (ZipInputStream str = new ZipInputStream(source)) {
            ZipEntry entry;
            while ((entry = str.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    FileUtil.createFolder(projectRoot, entry.getName());
                    continue;
                }
                String entryName = entry.getName();
                byte[] bytes = readAllBytes(str);
                if ("pom.xml".equals(entryName)) {
                    bytes = filterPomXml(bytes);
                } else if ("module.hl".equals(entryName)) {
                    bytes = filterModuleHl(bytes);
                } else if ("src/main/hl/Main.hl".equals(entryName)) {
                    bytes = filterMainHl(bytes);
                    entryName = "src/main/hl/" + packagePath() + "/Main.hl";
                }
                FileObject fo = FileUtil.createData(projectRoot, entryName);
                try (OutputStream out = fo.getOutputStream()) {
                    out.write(bytes);
                }
            }
        }
        FileUtil.createFolder(projectRoot, HLSourcesImpl.TEST_ROOT);
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) >= 0) {
            if (n > 0) {
                out.write(buffer, 0, n);
            }
        }
        return out.toByteArray();
    }

    private String groupId() {
        Object v = wiz.getProperty("groupId");
        String s = v == null ? "" : String.valueOf(v).trim();
        return s.isEmpty() ? "com.example" : s;
    }

    private String artifactId() {
        Object v = wiz.getProperty("name");
        String s = v == null ? "" : String.valueOf(v).trim();
        return s.isEmpty() ? "hadra-app" : s;
    }

    private String version() {
        Object v = wiz.getProperty("version");
        String s = v == null ? "" : String.valueOf(v).trim();
        return s.isEmpty() ? "1.0.0" : s;
    }

    /** The package of the generated sources: the group id and the artifact id, lowercase and free of punctuation. */
    private String packageName() {
        return sanitizePackagePart(groupId()).toLowerCase(java.util.Locale.ROOT) + "." + artifactSegment(artifactId());
    }

    /** `hadra-app` is `hadraapp`: a lowercase Java identifier, never the module class (the artifact id) itself. */
    private static String artifactSegment(String artifactId) {
        StringBuilder sb = new StringBuilder();
        for (char c : (artifactId == null ? "" : artifactId).toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        if (sb.length() == 0) {
            return "app";
        }
        return Character.isLetter(sb.charAt(0)) ? sb.toString() : "a" + sb;
    }

    private String packagePath() {
        return packageName().replace('.', '/');
    }

    private static String sanitizePackagePart(String dotted) {
        String[] items = (dotted == null || dotted.isBlank() ? "com.example" : dotted.trim()).split("\\.");
        StringBuilder sb = new StringBuilder();
        for (String item : items) {
            if (sb.length() > 0) {
                sb.append('.');
            }
            sb.append(sanitizeSegment(item));
        }
        return sb.toString();
    }

    private static String sanitizeSegment(String raw) {
        String s = raw == null ? "" : raw.trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isJavaIdentifierPart(c)) {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        if (sb.length() == 0) {
            return "app";
        }
        if (!Character.isJavaIdentifierStart(sb.charAt(0))) {
            sb.insert(0, '_');
        }
        return sb.toString();
    }

    private byte[] filterMainHl(byte[] original) {
        try {
            String body = new String(original, StandardCharsets.UTF_8);
            body = body.replace("__PACKAGE_NAME__", packageName());// the package itself is the folder: no `def package` needed
            return body.getBytes(StandardCharsets.UTF_8);
        } catch (Exception ex) {
            Exceptions.printStackTrace(ex);
            return original;
        }
    }

    private byte[] filterModuleHl(byte[] original) {
        try {
            String text = new String(original, StandardCharsets.UTF_8);
            text = text.replace("__GROUP_ID__", groupId())
                    .replace("__ARTIFACT_ID__", artifactId())
                    .replace("__VERSION__", version());
            return text.getBytes(StandardCharsets.UTF_8);
        } catch (Exception ex) {
            Exceptions.printStackTrace(ex);
            return original;
        }
    }

    private byte[] filterPomXml(byte[] original) {
        try {
            String xml = new String(original, StandardCharsets.UTF_8);
            xml = xml.replace("__GROUP_ID__", groupId())
                    .replace("__ARTIFACT_ID__", artifactId())
                    .replace("__VERSION__", version())
                    .replace("__NAME__", groupId() + "." + artifactId());
            return xml.getBytes(StandardCharsets.UTF_8);
        } catch (Exception ex) {
            Exceptions.printStackTrace(ex);
            return original;
        }
    }
}
