package net.hl.compiler.stages.generators.java;

import java.io.IOException;
import net.hl.compiler.core.HOptions;
import net.hl.compiler.core.HProject;

import java.util.logging.Logger;
import net.hl.compiler.HL;
import net.hl.compiler.core.HTask;
import net.hl.compiler.stages.AbstractHStage;
import net.thevpc.nuts.command.NExec;
import net.thevpc.nuts.command.NExecutionType;
import net.thevpc.nuts.io.NExecOutput;
import net.thevpc.nuts.time.NDuration;

public class HStage11JavaRun extends AbstractHStage {

    private static final Logger LOG = Logger.getLogger(HStage11JavaRun.class.getName());

    @Override
    public HTask[] getTasks() {
        return new HTask[]{HTask.RUN};
    }

    @Override
    public boolean isEnabled(HProject project, HL options) {
        if ((options.containsAnyTask(HTask.RUN))) {
            if (options.containsAllTasks(HTask.JAVA)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void processProject(HProject project, HOptions options) {

        HJavaContextHelper jn = HJavaContextHelper.of(project);
        if (jn.getOutputJarFile() != null) {
            try {
                NExec.of()
                        .command(buildCommand(jn.getOutputJarFile().getCanonicalPath(), options.getProgramArgs()))
                        .sleepDuration(NDuration.ofSeconds(1))
                        .err(NExecOutput.ofRedirect())
                        .failFast(true)
                        .executionType(NExecutionType.EMBEDDED)
                        .run();
                return;
            } catch (IOException ex) {
                project.log().jerror("RJ01", "run", null, "error executing jar", ex);
                return;
            } catch (RuntimeException ex) {
                // no Nuts workspace resolves the jar (the tool was started with a plain `java -cp`): run it here, on this JVM's class path,
                // which already carries the runtime library
                LOG.log(java.util.logging.Level.INFO, "nuts could not run the jar ({0}); running it in this JVM", ex.getMessage());
                runInProcess(project, jn.getOutputJarFile(), options.getProgramArgs());
            }
        }
    }

    private static java.util.List<String> buildCommand(String jar, java.util.List<String> args) {
        java.util.List<String> c = new java.util.ArrayList<>();
        c.add(jar);
        c.addAll(args);
        return c;
    }

    private void runInProcess(HProject project, java.io.File jar, java.util.List<String> args) {
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar);
             java.net.URLClassLoader cl = new java.net.URLClassLoader(new java.net.URL[]{jar.toURI().toURL()}, getClass().getClassLoader())) {
            java.util.List<Class<?>> mains = new java.util.ArrayList<>();
            for (java.util.Enumeration<java.util.jar.JarEntry> en = jf.entries(); en.hasMoreElements(); ) {
                String n = en.nextElement().getName();
                if (n.endsWith(".class") && !n.contains("$") && !n.startsWith("META-INF")) {
                    Class<?> c = cl.loadClass(n.substring(0, n.length() - 6).replace('/', '.'));
                    try {
                        java.lang.reflect.Method m = c.getMethod("main", String[].class);
                        if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                            mains.add(c);
                        }
                    } catch (NoSuchMethodException ignore) {
                        // not an entry point
                    }
                }
            }
            if (mains.size() != 1) {
                project.log().jerror("RJ02", "run", null, mains.isEmpty() ? "no class with a main method in " + jar.getName()
                        : "several classes have a main method (" + mains + "); run the jar with `java -cp` and name one");
                return;
            }
            Thread.currentThread().setContextClassLoader(cl);
            try {
                mains.get(0).getMethod("main", String[].class).invoke(null, (Object) args.toArray(new String[0]));
            } catch (java.lang.reflect.InvocationTargetException ex) {
                Throwable t = ex.getCause() == null ? ex : ex.getCause();
                // keep the program's own frames: the ones below are this reflective call and the tool that started it
                StackTraceElement[] st = t.getStackTrace();
                int keep = st.length;
                for (int i = 0; i < st.length; i++) {
                    if (st[i].getClassName().equals(getClass().getName())) {
                        keep = i;
                        break;
                    }
                }
                t.setStackTrace(java.util.Arrays.copyOf(st, keep));
                t.printStackTrace();
                project.log().jerror("RJ03", "run", null, "the program failed: " + t);
            }
        } catch (Exception ex) {
            project.log().jerror("RJ01", "run", null, "error executing jar", ex);
        }
    }

}
