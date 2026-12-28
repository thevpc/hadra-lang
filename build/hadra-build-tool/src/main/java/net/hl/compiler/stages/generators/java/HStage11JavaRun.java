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
            java.io.File jar = jn.getOutputJarFile();
            try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar)) {
                java.util.List<String> mains = findMainClasses(jf);
                if (mains.size() != 1) {
                    project.log().jerror("RJ02", "run", null, mains.isEmpty() ? "no class with a main method in " + jar.getName()
                            : "several classes have a main method (" + mains + "); run the jar with `java -cp` and name one");
                    return;
                }
                String mainClass = mains.get(0);
                try {
                    NExec.of()
                            .command(buildCommand(project, jar, mainClass, options.getProgramArgs(), options.getClassPath()))
                            .sleepDuration(NDuration.ofSeconds(1))
                            .out(NExecOutput.ofStream((java.io.OutputStream) System.out))// the JVM's current stdout (a caller may have replaced it to capture the program's output)
                            .err(NExecOutput.ofRedirect())
                            .failFast(true)
                            .executionType(NExecutionType.EMBEDDED)
                            .run();
                    return;
                } catch (RuntimeException ex) {
                    if (!isLaunchFailure(ex)) {
                        throw ex;
                    }
                    // no Nuts workspace resolves the java executable (the tool was started with a plain `java -cp`):
                    // run it here, on this JVM's class path, which already carries the runtime library
                    LOG.log(java.util.logging.Level.FINE, "nuts could not run the jar ({0}); running it in this JVM", ex.getMessage());
                    runInProcess(project, jar, mainClass, options.getProgramArgs());
                }
            } catch (IOException ex) {
                project.log().jerror("RJ01", "run", null, "error executing jar", ex);
            }
        }
    }

    private static java.util.List<String> findMainClasses(java.util.jar.JarFile jf) throws IOException {
        java.util.List<String> mains = new java.util.ArrayList<>();
        for (java.util.Enumeration<java.util.jar.JarEntry> en = jf.entries(); en.hasMoreElements(); ) {
            String n = en.nextElement().getName();
            if (n.endsWith(".class") && !n.contains("$") && !n.startsWith("META-INF")) {
                String className = n.substring(0, n.length() - 6).replace('/', '.');
                try (java.io.DataInputStream in = new java.io.DataInputStream(jf.getInputStream(jf.getEntry(n)))) {
                    if (hasMainMethod(in)) {
                        mains.add(className);
                    }
                }
            }
        }
        return mains;
    }

    // minimal class-file scan for a static void main(String[]) method
    private static boolean hasMainMethod(java.io.DataInputStream in) throws IOException {
        if (in.readInt() != 0xCAFEBABE) {
            return false;
        }
        in.readUnsignedShort(); // minor
        in.readUnsignedShort(); // major
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        int[] classNameIndex = new int[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1: // Utf8
                    utf8[i] = in.readUTF();
                    break;
                case 3: // Integer
                case 4: // Float
                    in.skipBytes(4);
                    break;
                case 5: // Long
                case 6: // Double
                    in.skipBytes(8);
                    i++; // takes two slots
                    break;
                case 7: // Class
                    classNameIndex[i] = in.readUnsignedShort();
                    break;
                case 8: // String
                case 16: // MethodType
                case 19: // Module
                case 20: // Package
                    in.skipBytes(2);
                    break;
                case 9: // Fieldref
                case 10: // Methodref
                case 11: // InterfaceMethodref
                case 12: // NameAndType
                case 17: // Dynamic
                case 18: // InvokeDynamic
                    in.skipBytes(4);
                    break;
                case 15: // MethodHandle
                    in.skipBytes(3);
                    break;
                default:
                    throw new IOException("unsupported constant pool tag " + tag);
            }
        }
        in.skipBytes(6); // access_flags, this_class, super_class
        int interfaces = in.readUnsignedShort();
        in.skipBytes(interfaces * 2);
        int fields = in.readUnsignedShort();
        for (int i = 0; i < fields; i++) {
            in.skipBytes(6);
            skipAttributes(in);
        }
        int methods = in.readUnsignedShort();
        for (int i = 0; i < methods; i++) {
            int access = in.readUnsignedShort();
            int nameIndex = in.readUnsignedShort();
            int descIndex = in.readUnsignedShort();
            skipAttributes(in);
            if ((access & 0x0008) != 0 // ACC_STATIC
                    && "main".equals(utf8[nameIndex])
                    && "([Ljava/lang/String;)V".equals(utf8[descIndex])) {
                return true;
            }
        }
        return false;
    }

    private static void skipAttributes(java.io.DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.skipBytes(2); // name index
            int len = in.readInt();
            in.skipBytes(len);
        }
    }

    private static boolean isLaunchFailure(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof java.io.IOException) {
                return true;
            }
            if (t instanceof net.thevpc.nuts.command.NExecutionException
                    && ((net.thevpc.nuts.command.NExecutionException) t).exitCode() == 255) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private static java.util.List<String> buildCommand(HProject project, java.io.File jar, String mainClass, java.util.List<String> args,
                                                       java.util.Collection<String> extraClassPath) {
        java.util.LinkedHashSet<String> cpEntries = new java.util.LinkedHashSet<>();
        cpEntries.add(jar.getAbsolutePath());
        for (String extra : extraClassPath) {
            cpEntries.add(new java.io.File(extra).getAbsolutePath());
        }
        if (project.getIndexedProject() != null) {
            for (net.hl.compiler.utils.DepIdAndFile dep : project.getIndexedProject().getDependencies()) {
                if (dep.getFile() != null) {
                    cpEntries.add(new java.io.File(dep.getFile()).getAbsolutePath());
                }
            }
        }
        for (net.hl.compiler.utils.DepIdAndFile dep : net.hl.compiler.stages.HStageUtils.resolveLangPaths(null, null, true, true, true)) {
            if (dep.getFile() != null) {
                cpEntries.add(new java.io.File(dep.getFile()).getAbsolutePath());
            }
        }
        String runtimeCp = System.getProperty("java.class.path");
        if (runtimeCp != null) {
            for (String e : runtimeCp.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
                if (!e.isEmpty()) {
                    cpEntries.add(e);
                }
            }
        }
        java.util.List<String> c = new java.util.ArrayList<>();
        java.io.File javaExe = new java.io.File(System.getProperty("java.home"), "bin/java");
        if (!javaExe.isFile()) {
            javaExe = new java.io.File(System.getProperty("java.home"), "bin/java.exe");
        }
        c.add(javaExe.isFile() ? javaExe.getAbsolutePath() : "java");
        c.add("-cp");
        c.add(String.join(java.io.File.pathSeparator, cpEntries));
        c.add(mainClass);
        if (args != null) {
            c.addAll(args);
        }
        return c;
    }

    private void runInProcess(HProject project, java.io.File jar, String mainClass, java.util.List<String> args) {
        try (java.net.URLClassLoader cl = new java.net.URLClassLoader(new java.net.URL[]{jar.toURI().toURL()}, getClass().getClassLoader())) {
            Class<?> main = cl.loadClass(mainClass);
            Thread.currentThread().setContextClassLoader(cl);
            try {
                main.getMethod("main", String[].class).invoke(null, (Object) args.toArray(new String[0]));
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
