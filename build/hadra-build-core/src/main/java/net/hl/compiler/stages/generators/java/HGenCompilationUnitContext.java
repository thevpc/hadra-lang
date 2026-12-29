package net.hl.compiler.stages.generators.java;

import net.thevpc.jeep.JType;
import net.thevpc.jeep.JTypes;

import java.util.*;

public class HGenCompilationUnitContext {
    private Map<String, String> simpleToFullImport = new LinkedHashMap<>();
    private Map<String, String> simpleToFullStaticImport = new LinkedHashMap<>();
    private JTypes types;
    private JType currentType;
    private HGenGlobalContext genGlobalContext;
    private boolean moduleClass;

    public HGenCompilationUnitContext(HGenGlobalContext genGlobalContext, JTypes types) {
        this.genGlobalContext = genGlobalContext;
        this.types = types;
    }

    public boolean isModuleClass() {
        return moduleClass;
    }

    public HGenCompilationUnitContext setModuleClass(boolean moduleClass) {
        this.moduleClass = moduleClass;
        return this;
    }

    public JType getCurrentType() {
        return currentType;
    }

    public HGenCompilationUnitContext setCurrentType(JType currentType) {
        this.currentType = currentType;
        return this;
    }

    public HGenGlobalContext global() {
        return genGlobalContext;
    }

    public JTypes types() {
        return types;
    }

    public List<String> imports() {
        return new ArrayList<>(simpleToFullImport.values());
    }
    public List<String> staticImports() {
        return new ArrayList<>(simpleToFullStaticImport.values());
    }

    public String nameWithImports(JType type) {
        return nameWithImports(type,false,false);
    }
    public String nameWithImports(JType type, boolean staticImport) {
        return nameWithImports(type,staticImport,false);
    }

    /** the classes declared inside a function body: full name -> the name they were declared with (a local class is never imported or qualified) */
    private final java.util.Map<String, String> localTypes = new java.util.HashMap<>();

    public void addLocalType(String fullName, String declaredName) {
        localTypes.put(fullName, declaredName);
    }

    public String nameWithImports(JType type, boolean staticImport, boolean noPrimitive) {
            if (type != null && !type.isArray() && localTypes.containsKey(type.getName())) {
                return localTypes.get(type.getName());
            }
            if (type instanceof net.thevpc.jeep.JTypeVariable) {
                // T is written as is: it is neither imported nor qualified
                return type.getName();
            }
            if(type.isArray()){
                JType ta= type;
                String s = nameWithImports(ta.rootComponentType());
                for (int i = 0; i < ta.arrayDimension(); i++) {
                    s+="[]";
                }
                return s;
            }
            if(type.isRawType()){
                if (type.isPrimitive()) {
                    if (noPrimitive) {
                        return nameWithImports(type.boxed(),noPrimitive);
                    }
                    return type.getName();
                }
                StringBuilder sb = new StringBuilder();
                while (true) {
                    if (sb.length() > 0) {
                        sb.insert(0, ".");
                    }
                    String simple = type.getSimpleName();
                    if (type.getDeclaringType() != null && simple.indexOf('$') >= 0) {
                        // a nested class named by its binary name (Map$Entry) is written Entry: the declaring type is added below
                        simple = simple.substring(simple.lastIndexOf('$') + 1);
                    }
                    sb.insert(0, simple);
                    JType dt = type.getDeclaringType();
                    if (dt == null) {
                        String ns = type.getPackageName();
                        if(ns==null){
                            ns="";
                        }
                        String full=ns;
                        String simpleName = sb.toString();
                        // a nested type (`Map.Entry`) is imported through its outermost class: `import java.util.Map;`
                        String outer = simpleName.indexOf('.') < 0 ? simpleName : simpleName.substring(0, simpleName.indexOf('.'));
                        String nestedTail = simpleName.substring(outer.length());
                        if (full.isEmpty()) {
                            full = simpleName;
                        } else {
                            if (full.equals("java.lang")) {
                                return sb.toString();
                            }
                            full += "." + simpleName;
                        }
                        String s = currentType==null?null:currentType.getPackageName();
                        if(s==null){
                            s="";
                        }
                        if(full.isEmpty() || s.equals(ns)){
                            return simpleName;
                        }
                        if(staticImport) {
                            String fullWithWildcard = full + ".*";
                            if (simpleToFullStaticImport.containsKey(simpleName)) {
                                if (fullWithWildcard.equals(simpleToFullStaticImport.get(simpleName))) {
                                    return simpleName;
                                } else {
                                    return full;
                                }
                            } else {
                                simpleToFullStaticImport.put(simpleName, fullWithWildcard);
                                return simpleName;
                            }
                        }else{
                            String fullOuter = full.substring(0, full.length() - nestedTail.length());
                            if (simpleToFullImport.containsKey(outer)) {
                                if (fullOuter.equals(simpleToFullImport.get(outer))) {
                                    return simpleName;
                                } else {
                                    return full;
                                }
                            } else {
                                simpleToFullImport.put(outer, fullOuter);
                                return simpleName;
                            }
                        }
                    }
                    type = dt;
                }
            }
            String rawFullString = nameWithImports(type.getRawType(), false);
//        String name = type.name();
//            if (rawFullString.equals(currentType.rawType().name())
//                    || Objects.equals(currentType.packageName(), type.packageName())) {
//                String n = type.simpleName();
//                while (true) {
//                    type = type.declaringType();
//                    if (type == null) {
//                        return n;
//                    }
//                    n = type.simpleName() + "." + n;
//                }
//            }
            JType[] jTypeOrVariables = type.getActualTypeArguments();
            if (jTypeOrVariables.length > 0) {
                StringBuilder sb = new StringBuilder();
                sb.append(rawFullString);
                sb.append("<");
                for (int i = 0; i < jTypeOrVariables.length; i++) {
                    if(i>0){
                        sb.append(",");
                    }
                    sb.append(nameWithImports(jTypeOrVariables[i],staticImport,true));
                }
                sb.append(">");
                return sb.toString();
            }
            throw new IllegalArgumentException("Unexpected");

    }
}
