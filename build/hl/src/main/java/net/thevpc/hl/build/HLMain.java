package net.thevpc.hl.build;

import net.hl.compiler.cli.HLCli;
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

    public static void main(String[] args) {
        NApplication.builder(args).run();
    }

    /** the candidates of the shell completion: the commands, then the options */
    @NAppComplete
    public void complete() {
        NCmdLine cmdLine = NApplication.of().cmdLine();
        cmdLine.matcher()
                .when("--root", "-r").asEntry(a -> { })
                .when("--module", "--tests", "--format").asEntry(a -> { })
                .when("--incremental", "-i", "--quiet", "-q", "--verbose", "-v", "--offline", "--java", "--c", "--c++", "--cpp", "--cs", "--c#",
                        "--single-file", "--workspace", "--contracts", "--skip-tests", "--sign", "--run", "--clean").asFlag(a -> { })
                .whenNonOption().asArg(a -> { })
                .withDefaults()
                .requireAll();
        cmdLine.printCompleteResult();
    }

    /** `hl <command> ...`: the command line is the one of {@link HLCli} (doc/spec/HL-CLI.md); the exit code is its */
    @NAppRun
    public void run() {
        java.util.List<String> args = NApplication.of().cmdLine().toStringList();
        int code = HLCli.run(args.toArray(new String[0]), java.nio.file.Paths.get("").toAbsolutePath(), System.out, System.err);
        if (code != 0) {
            throw new NExecutionException(NMsg.ofP("hl failed"), code);
        }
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
