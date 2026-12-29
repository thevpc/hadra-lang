package net.hl.compiler.index;

import net.hl.compiler.ast.HNDeclareType;
import net.hl.compiler.ast.HNExtends;
import net.hl.compiler.utils.HSharedUtils;
import net.thevpc.jeep.JIndexDocument;
import net.thevpc.jeep.JType;
import net.thevpc.jeep.core.index.DefaultJIndexDocument;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class HIndexedClass implements HIndexedElement {
    private String simpleName;
    private String simpleName2;
    private String fullName;
    private String declaringType;
    private String packageName;
    private String[] superTypes;
    /** parallel to {@link #superTypes}: the type arguments as written (`Integer`, `String, Int`), or "" */
    private String[] superTypeArguments = new String[0];
    private String[] imports;
    private String[] exports;
    private AnnInfo[] annotations;
    private String source;
    private String[] typeParameters = new String[0];
    /** per type parameter, the full names of its upper bounds once resolved (null while unknown): shared by every model of the class */
    private volatile String[][] typeParameterBounds;

    public HIndexedClass(JType type, String source) {
        fullName = type.getName();
        simpleName = type.getSimpleName();
        simpleName2 = simpleName;
        JType nn = type.getDeclaringType();
        while (nn != null) {
            simpleName2 = nn.getName() + "." + simpleName2;
            nn = nn.getDeclaringType();// (it was `type.getDeclaringType()`: a nested class made this loop for ever)
        }

        if (type.getDeclaringType() != null) {
            declaringType = type.getDeclaringType().getName();
        } else {
            declaringType = "";
        }
        packageName = type.getPackageName();
        this.source = source;
        this.annotations = type.getAnnotations().stream().map(AnnInfo::new).toArray(AnnInfo[]::new);
        imports = new String[0];
        List<String> superTypesList = new ArrayList<>();
        for (JType extend : type.getParents()) {
            superTypesList.add(extend.getName());
        }
        this.superTypes = superTypesList.toArray(new String[0]);
        this.exports = new String[0]; //fix me;
        List<String> tps = new ArrayList<>();
        for (net.thevpc.jeep.JTypeVariable v : type.getTypeParameters()) {
            tps.add(v.getName());
        }
        this.typeParameters = tps.toArray(new String[0]);
        // bounds already resolved on the type (class Pair<A, B extends Number>) travel with the entry
        net.thevpc.jeep.JTypeVariable[] vars = type.getTypeParameters();
        for (int i = 0; i < vars.length; i++) {
            net.thevpc.jeep.JType[] ub = vars[i].upperBounds();
            if (ub != null && ub.length > 0 && !(ub.length == 1 && ub[0] != null && ub[0].getName().equals("java.lang.Object"))) {
                setTypeParameterBounds(i, java.util.Arrays.stream(ub).map(net.thevpc.jeep.JType::getName).toArray(String[]::new));
            }
        }
    }

    public HIndexedClass(HNDeclareType type, String source) {
        fullName = type.getFullName();
        simpleName = type.getName();
        simpleName2 = simpleName;
        HNDeclareType nn = type.getDeclaringType();
        while (nn != null) {
            simpleName2 = nn.getName() + "." + simpleName2;
            nn = nn.getDeclaringType();
        }

        if (type.getDeclaringType() != null) {
            declaringType = type.getDeclaringType().getFullName();
        } else {
            declaringType = "";
        }
        packageName = type.getFullPackage();
        this.source = source;
        this.annotations = Arrays.stream(type.getAnnotations()).map(AnnInfo::new).toArray(AnnInfo[]::new);
        imports = HSharedUtils.getImports(type);
        List<String> superTypesList = new ArrayList<>();
        List<String> superArgs = new ArrayList<>();
        for (HNExtends extend : type.getExtends()) {
            superTypesList.add(extend.getFullName());
            String ta = extend.getTypeArguments();
            superArgs.add(ta == null || ta.length() < 2 ? "" : ta.substring(1, ta.length() - 1));
        }
        this.superTypes = superTypesList.toArray(new String[0]);
        this.superTypeArguments = superArgs.toArray(new String[0]);
        this.exports = new String[0]; //fix me;
        this.typeParameters = Arrays.stream(type.getTypeParameters()).map(net.thevpc.jeep.JTypeNameOrVariable::name).toArray(String[]::new);
    }

    public HIndexedClass(String simpleName, String simpleName2, String fullName, String declaringType, String packageName, String[] superTypes, String[] imports, AnnInfo[] annotations, String source) {
        this.simpleName = simpleName;
        this.simpleName2 = simpleName2;
        this.fullName = fullName;
        this.declaringType = declaringType;
        this.packageName = packageName;
        this.superTypes = superTypes;
        this.imports = imports;
        this.annotations = Arrays.stream(annotations).toArray(AnnInfo[]::new);
        this.source = source;
        this.exports = new String[0]; //fix me;
    }

    public String getSuperTypeArguments(int index) {
        return index < superTypeArguments.length ? superTypeArguments[index] : "";
    }

    /** names of the class's own type parameters, in declaration order (bounds are not indexed) */
    public String[] getTypeParameters() {
        return typeParameters;
    }

    public String[] getTypeParameterBounds(int index) {
        String[][] b = typeParameterBounds;
        return b == null || index >= b.length ? null : b[index];
    }

    public synchronized void setTypeParameterBounds(int index, String[] fullNames) {
        String[][] b = typeParameterBounds == null ? new String[typeParameters.length][] : typeParameterBounds.clone();
        if (index < b.length) {
            b[index] = fullNames;
        }
        typeParameterBounds = b;
    }

    public HIndexedClass setTypeParameters(String[] typeParameters) {
        this.typeParameters = typeParameters == null ? new String[0] : typeParameters;
        return this;
    }

    public String getFullName() {
        return fullName;
    }

    public String getSimpleName() {
        return simpleName;
    }

    public String getSimpleName2() {
        return simpleName2;
    }

    public String getDeclaringType() {
        return declaringType;
    }

    public String getPackageName() {
        return packageName;
    }

    public String[] getSuperTypes() {
        return superTypes;
    }

    public String[] getImports() {
        return imports;
    }

    public String[] getExports() {
        return exports;
    }

    public AnnInfo[] getAnnotations() {
        return annotations;
    }

    public String getSource() {
        return source;
    }

    @Override
    public JIndexDocument toDocument() {
        JIndexDocument doc = new DefaultJIndexDocument(getFullName());
        doc.add("fullName", fullName, true);
        doc.add("declaringType", declaringType, true);
        String ns = packageName;
        doc.add("package", ns, true);
        while (!ns.isEmpty()) {
            doc.add("packages", ns, true);
            int dot = ns.lastIndexOf('.');
            if (dot >= 0) {
                ns = ns.substring(0, dot);
            } else {
                ns = "";
            }
        }
        doc.add("simpleName", simpleName, true);
        doc.add("simpleName2", simpleName2, true);
        doc.add("annotations", Arrays.asList(annotations).toString(), false);
        doc.add("source", String.valueOf(source), false);
        doc.add("imports", String.join(";", Arrays.asList(imports)), false);

        doc.add("superTypes", String.join(";", Arrays.asList(superTypes)), true);
        for (String superType : superTypes) {
            doc.add("superType", superType, true);
        }
        return doc;
    }

    @Override
    public String getId() {
        return getFullName();
    }

    @Override
    public String toString() {
        return "HLIndexedClass{" +
                "simpleName='" + simpleName + '\'' +
                ", simpleName2='" + simpleName2 + '\'' +
                ", fullName='" + fullName + '\'' +
                ", declaringType='" + declaringType + '\'' +
                ", package='" + packageName + '\'' +
                ", superTypes=" + Arrays.toString(superTypes) +
                ", imports=" + Arrays.toString(imports) +
                ", exports=" + Arrays.toString(exports) +
                ", annotations=" + Arrays.asList(annotations).toString() +
                ", source='" + source + '\'' +
                '}';
    }
}
