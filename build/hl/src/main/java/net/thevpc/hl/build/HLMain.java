package net.thevpc.hl.build;

import net.hl.compiler.HL;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HTask;
import net.thevpc.nuts.app.*;
import net.thevpc.nuts.artifact.NId;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.command.NCommandConfig;
import net.thevpc.nuts.command.NCustomCmd;
import net.thevpc.nuts.command.NExecutionException;
import net.thevpc.nuts.core.NWorkspace;
import net.thevpc.nuts.text.NMsg;

@NApp
public class HLMain {

    private static final String PREFERRED_ALIAS = "hl";
    boolean noMoreOptions = false;
    HL hl;
    /** `hl sync-maven|check-maven|deps [dir…]`: the module commands, run instead of a compilation */
    String moduleCommand;
    java.util.List<String> moduleDirs = new java.util.ArrayList<>();

    /** what follows `--`: the program's own arguments, kept out of the tool's command line */
    private static final java.util.List<String> PROGRAM_ARGS = new java.util.ArrayList<>();

    public static void main(String[] args) {
        int dd = java.util.Arrays.asList(args).indexOf("--");
        if (dd >= 0) {
            PROGRAM_ARGS.addAll(java.util.Arrays.asList(args).subList(dd + 1, args.length));
            args = java.util.Arrays.copyOf(args, dd);
        }
        NApplication.builder(args).run();
    }


    private NCmdLine parseCmdLine() {
        NCmdLine cmdLine = NApplication.of().cmdLine();
        cmdLine.matcher()
                .when("--contracts").asFlag(a -> { })
                .when("--clean").and(c -> !noMoreOptions).asFlag(a -> hl.setTask(HTask.CLEAN, a.booleanValue()))
                .when("--java").and(c -> !noMoreOptions).asFlag(a -> hl.setTask(HTask.JAVA, a.booleanValue()))
                .when("--c").and(c -> !noMoreOptions).asFlag(a -> hl.setTask(HTask.C, a.booleanValue()))
                .when("--c++", "--cpp").and(c -> !noMoreOptions).asFlag(a -> hl.setTask(HTask.CPP, a.booleanValue()))
                .when("--cs", "--c#").and(c -> !noMoreOptions).asFlag(a -> hl.setTask(HTask.CS, a.booleanValue()))
                .when("--run").and(c -> !noMoreOptions).asFlag(a -> hl.setTask(HTask.RUN, a.booleanValue()))
                .when("--verbose", "-v").and(c -> !noMoreOptions).asFlag(a -> {
                    if (a.booleanValue()) {
                        hl.setLogLevel(java.util.logging.Level.INFO);
                    }
                })
                .when("--log-level").and(c -> !noMoreOptions).asEntry(a ->
                        hl.setLogLevel(java.util.logging.Level.parse(a.stringValue().toUpperCase()))
                )
                .when("--incremental", "-i").and(c -> !noMoreOptions).asFlag(a -> hl.setIncremental(a.booleanValue()))
                .when("--root", "-r").and(c -> !noMoreOptions).asEntry(a -> hl.setProjectRoot(a.stringValue()))
                .whenNonOption().asArg(a -> {
                    // a file name or URL is the argument itself: `stringValue()` would ask for a `key=value` and fail with "missing value"
                    String s = a.image();
                    if (moduleCommand == null && !noMoreOptions && (s.equals("sync-maven") || s.equals("check-maven") || s.equals("deps") || s.equals("check"))) {
                        moduleCommand = s;
                        noMoreOptions = true;
                    } else if (moduleCommand != null) {
                        moduleDirs.add(s);
                    } else if (isURL(s)) {
                        hl.addSourceFileURL(s);
                    } else {
                        hl.addSourceFile(s);
                    }
                    noMoreOptions = true;
                })
                .withDefaults()
                .requireAll();
        return cmdLine;
    }

    @NAppComplete
    public void complete() {
        parseCmdLine().printCompleteResult();
    }

    @NAppRun
    public void run() {
        hl = HL.create();
        hl.setProgramArgs(PROGRAM_ARGS);
        NCmdLine cmdLine = parseCmdLine();
        if ("check".equals(moduleCommand)) {
            // `hl check --contracts <file>…`: the roles of the classes and the edges between roles
            java.util.List<String> texts = new java.util.ArrayList<>();
            try {
                for (String f : moduleDirs) {
                    if (!f.startsWith("--")) {
                        texts.add(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(f)), java.nio.charset.StandardCharsets.UTF_8));
                    }
                }
            } catch (java.io.IOException ex) {
                throw new NExecutionException(NMsg.ofP(ex.getMessage()), 201);
            }
            System.out.print(net.hl.compiler.stages.HStage01Parser.contractReport(texts));
            return;
        }
        if (moduleCommand != null) {
            java.util.List<String> a = new java.util.ArrayList<>();
            a.add(moduleCommand.equals("sync-maven") ? "sync" : moduleCommand.equals("check-maven") ? "check" : "deps");
            a.addAll(moduleDirs.isEmpty() ? java.util.Collections.singletonList(".") : moduleDirs);
            int code;
            try {
                code = net.hl.compiler.module.HSyncMaven.run(a.toArray(new String[0]));
            } catch (java.io.IOException ex) {
                throw new NExecutionException(NMsg.ofP(ex.getMessage()), 201);
            }
            if (code != 0) {
                throw new NExecutionException(NMsg.ofP("hl " + moduleCommand + " failed"), code);
            }
            return;
        }
        final HProject e = hl.compile();
        if (!e.isSuccessful()) {
            String m = "compilation failed with ";
            m += e.getErrorCount() > 1 ? (e.getErrorCount() + " errors") : "1 error";
            if (e.getWarningCount() > 0) {
                m += (" and " + (e.getWarningCount() > 1 ? (e.getWarningCount() + " errors") : "1 error"));
            }
            throw new NExecutionException(NMsg.ofP(m), 201);
        }
    }

    private boolean isURL(String s) {
        return s.startsWith("file:")
                || s.startsWith("http:")
                || s.startsWith("https:");
    }

    @NAppUninstall
    public void onUninstallApplication() {
        NWorkspace.of().removeCommandIfExists(PREFERRED_ALIAS);
        NWorkspace.of().saveConfig();
    }

    @NAppUpdate
    public void onUpdateApplication() {
        onInstallApplication();
    }

    @NAppInstall
    public void onInstallApplication() {
        NWorkspace ws = NWorkspace.of();
        NApplication app = NApplication.of();
        NId appId = app.id().get();
        NCustomCmd a = ws.findCommand(PREFERRED_ALIAS, appId, appId);
        boolean update = false;
        boolean add = false;
        if (a != null) {
            update = true;
        } else if (ws.findCommand(PREFERRED_ALIAS) == null) {
            add = true;
        }
        if (update || add) {
            ws
                    .addCommand(new NCommandConfig()
                            .name(PREFERRED_ALIAS)
                            .owner(appId)
                            .command(appId.shortName())
                    );
            ws.saveConfig();
        }
    }


}
