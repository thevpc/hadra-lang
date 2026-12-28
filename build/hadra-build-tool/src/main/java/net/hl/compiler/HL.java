package net.hl.compiler;

import java.io.File;

import net.thevpc.jeep.source.JTextSourceRoot;
import net.thevpc.jeep.util.Chronometer;
import net.hl.compiler.core.*;
import net.hl.compiler.index.HIndexerImpl;
import net.hl.compiler.stages.*;
import net.hl.compiler.stages.generators.java.HStage08JavaTransform;
import net.hl.compiler.stages.generators.java.HStage09JavaGenerator;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import net.hl.compiler.stages.generators.java.HStage10JavaCompiler;
import net.hl.compiler.index.HIndexer;
import net.hl.compiler.stages.generators.java.HStage11JavaRun;
import net.hl.compiler.utils.StringUtils;
import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.text.NText;
import net.thevpc.nuts.text.NTextStyle;

/**
 * Hadra Language Build Tool
 */
public class HL extends HOptions<HL> {

    private static final Logger LOG = Logger.getLogger(HL.class.getName());
    //    public static final String NON_ID_CHARS = "\\[]{}()<>*+/~&|=£%'\"`;,.:#@!?-";
    private HProjectContext projectContext;

    public HL() {
        this((ClassLoader) null, null);
    }

    public HL(ClassLoader classLoader, HIndexer indexer) {
        this(new HadraLanguage(classLoader), indexer);
    }

    public HL(HadraContext language, HIndexer indexer) {
        this(new DefaultHLProjectContext(
                        language == null ? HadraLanguage.getSingleton() : language,
                        indexer == null ? new HIndexerImpl() : indexer,
                        null
                )
        );
    }

    public HL(HProjectContext projectContext) {
        if (projectContext == null || projectContext.indexer() == null || projectContext.languageContext() == null) {
            throw new NullPointerException();
        }
        this.projectContext = projectContext;
    }

    public static HL create(NSession session) {
        return new HL();
    }

    public static HL create() {
        return new HL();
    }

    public HadraContext languageContext() {
        return projectContext.languageContext();
    }

    public HProject compile() {
        net.hl.compiler.parser.HDialectV1.setImplicitEnvironment(getImplicitImports(), getImplicitSyntax());
        try {
            return compile0();
        } finally {
            net.hl.compiler.parser.HDialectV1.setImplicitEnvironment(null, null);
        }
    }

    private HProject compile0() {
        HL options = this;
        if (containsAnyTask(HTask.COMPILE, HTask.RUN)) {
            if (!containsAnyTask(HTask.getLanguagePorts().toArray(new HTask[0]))) {
                addTask(HTask.JAVA);
            }
        }

        if (getTasks().isEmpty()) {
            addTask(HTask.CLEAN);
            addTask(HTask.COMPILE);
            addTask(HTask.JAVA);
            addTask(HTask.RUN);
        }

        if (containsAnyTask(HTask.RUN)) {
            addTask(HTask.COMPILE);
        }
        if (!isIncremental() && containsAnyTask(HTask.COMPILE)) {
            // the output folder is rebuilt from the sources: classes of a file that was renamed or deleted must not survive into the jar
            addTask(HTask.CLEAN);
        }
        if (containsAnyTask(HTask.COMPILE, HTask.JAVA, HTask.C, HTask.CPP, HTask.CS)) {
            addTask(HTask.RESOLVED_AST);// generating code (without compiling it) needs the resolved tree too
        }
        if (containsAnyTask(HTask.RESOLVED_AST)) {
            addTask(HTask.AST);
        }

        HadraContext context = languageContext().newContext();
        NSession session = NSession.of();
        HProject project = new HProject(context, projectContext.indexer());
        Chronometer globalChronometer = Chronometer.start();
        if (project.log() instanceof HCompilerLog) {
            if (getLogLevel() != null) {
                ((HCompilerLog) project.log()).setMinLevel(getLogLevel());
            } else if (containsAnyTask(HTask.RUN)) {
                // running a program prints only the program's own output (plus warnings/errors)
                ((HCompilerLog) project.log()).setMinLevel(Level.WARNING);
            } else {
                ((HCompilerLog) project.log()).setMinLevel(Level.INFO);
            }
        }
        boolean showInfo = !(project.log() instanceof HCompilerLog)
                || ((HCompilerLog) project.log()).isInfoVisible();
        if (showInfo) {
            session.out().println(
                    StringUtils.center2(
                            "[ " + NText.ofStyled("Hadra Lang Build Tool", NTextStyle.primary(1)).toString()
                                    + " ]",
                            80, '-')
            );
        }
        project.log().jinfo("X000", null, null, "compiler started");

        if (sources().length == 0 && new File(".", "pom.xml").isFile()) {
            addSourceMavenProject(".");
        }
        if (sources().length == 0) {
            addSourceFile(".");
        }
        for (JTextSourceRoot source : sources()) {
            project.log().jinfo("X000", null, null, "input: {0}", source);
        }

        try {
            if (project.isSuccessful()) {
                List<HStage> stages = new ArrayList<>();
                stages.add(new HStage00CleanCompiler());
                stages.add(new HStage01Parser());
                stages.add(new HStage02Preprocessor());
                stages.add(new HStage03Indexer(false));
                stages.add(new HStage04DefinitionResolver(false));
                stages.add(new HStage05CallResolver(false));
                stages.add(new HStage08JavaTransform(false));
                stages.add(new HStage09JavaGenerator());
                stages.add(new HStage10JavaCompiler());
                stages.add(new HStage11JavaRun());
                EnumSet<HTask> toProcessTarsks = EnumSet.copyOf(options.getTasks());
                for (int i = 0; i < stages.size(); i++) {
                    HStage stage = stages.get(i);
                    String stageName = stage.getClass().getSimpleName();
                    if (stage.isEnabled(project, options)) {
                        for (HTask task : HTask.expandDependencies(stage.getTasks())) {
                            toProcessTarsks.remove(task);
                        }
                        LOG.log(Level.FINE, "{0} ({1}/{2}) starting...", new Object[]{stageName, i + 1, stages.size()});
                        Chronometer chronometer = Chronometer.start(stageName);
                        stage.processProject(project, options);
                        LOG.log(Level.FINE, "{0} ({1}/{2}) took {3}", new Object[]{stageName, i + 1, stages.size(), chronometer.stop().getDuration()});
                        if (!project.isSuccessful()) {
                            break;
                        }
                    } else {
                        stage.isEnabled(project, options);
                    }
                }
                if (toProcessTarsks.size() > 0 && project.isSuccessful()) {
                    LOG.log(Level.SEVERE, "unsupported tasks : {0}", toProcessTarsks);
                    project.log().jerror("X000", null, null, "unsupported tasks : " + toProcessTarsks);
                }
            }
        } catch (Exception ex) {
            LOG.log(Level.FINE, "unexpected error : " + ex.toString(), ex);
            if (System.getProperty("hl.debug") != null) {
                ex.printStackTrace();
            }
            if (System.getProperty("hl.trace") != null) { ex.printStackTrace(); }
            project.log().jerror("X000", null, null, "unexpected error : " + ex.toString());
        }
        LOG.log(Level.FINE, "compilation finished with {0} errors and {1} warnings in {2}", new Object[]{
                project.getErrorCount(),
                project.getWarningCount(),
                globalChronometer.stop().getDuration()
        });
        project.log().printFooter();
        return project;
    }

}
