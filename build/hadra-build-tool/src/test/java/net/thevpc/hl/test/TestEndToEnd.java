package net.thevpc.hl.test;

import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** programs are compiled, run, and their output compared: the acceptance level for "it works" */
public class TestEndToEnd {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static void expectSources(String expectedStdout, String... sources) {
        RunHelper.Result r = RunHelper.runSources(sources);
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals(expectedStdout, r.stdout, r.toString());
    }

    private static void expect(String source, String expectedStdout) {
        RunHelper.Result r = RunHelper.run(source);
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals(expectedStdout, r.stdout, r.toString());
    }

    @Test
    public void hello() {
        expect("println(\"hello world\");", "hello world\n");
    }

    @Test
    public void arithmetic() {
        expect("int x=4;\nprintln(x+1);\nprintln(x*3-2);", "5\n10\n");
    }

    @Test
    public void functionsAndRecursion() {
        expect("fun int fact(int n){ if(n<=1) return 1; return n*fact(n-1); }\nprintln(fact(5));\nprintln(fact(10));", "120\n3628800\n");
    }

    @Test
    public void expressionBodiedFunction() {
        expect("fun int sq(int x)-> x*x;\nprintln(sq(7));", "49\n");
    }

    @Test
    public void whileAndFor() {
        expect("int s=0;\nfor(int i=1;i<=10;i++){ s+=i; }\nprintln(s);\nint b=3;\nwhile(b>0){ println(b--); }", "55\n3\n2\n1\n");
    }

    @Test
    public void stringConcatAndInterpolation() {
        expect("String a=\"x\";\nString b=a+\"y\";\nprintln(b);\nint n=3;\nprintln($\"n=$n, n+1=${n+1}\");", "xy\nn=3, n+1=4\n");
    }

    @Test
    public void listsAndMaps() {
        expect("import java.util.*;\nList<String> l=ArrayList();\nl.add(\"a\");\nl.add(\"b\");\nprintln(l.size());\nprintln(l[1]);\nMap<String,Integer> m=HashMap();\nm.put(\"k\",5);\nprintln(m.get(\"k\"));", "2\nb\n5\n");
    }

    @Test
    public void arrays() {
        expect("int[] a=[1,2,3];\nprintln(a.length);\nprintln(a[2]);\na[0]=9;\nprintln(a[0]);", "3\n3\n9\n");
    }

    @Test
    public void ifElse() {
        expect("int x=5;\nif(x>3){ println(\"big\"); } else { println(\"small\"); }", "big\n");
    }

    @Test
    public void classes() {
        expect("class Counter{ int n; fun void inc(){ n++; } fun int get()-> n; }\nCounter c=Counter();\nc.inc();\nc.inc();\nprintln(c.get());", "2\n");
    }

    @Test
    public void tuples() {
        expect("var u=(1,2.0);\nprintln(u._1);\nprintln(u._2);", "1\n2.0\n");
    }

    @Test
    public void lambdas() {
        expect("import java.util.function.*;\nFunction<Integer,Integer> f=(x)->x+1;\nprintln(f.apply(4));", "5\n");
    }

    @Test
    public void tryCatch() {
        expect("try{ int z=Integer.parseInt(\"x\"); println(z); }catch(NumberFormatException e){ println(\"bad\"); }", "bad\n");
    }

    @Test
    public void lambdaPassedToLibraryMethod() {
        expect("import java.util.*;\nList<Integer> l=ArrayList();\nl.add(1);\nl.add(2);\nl.forEach(x->println(x*10));", "10\n20\n");
    }

    @Test
    public void lambdaPassedToUserFunction() {
        expect("import java.util.function.*;\nfun int twice(IntUnaryOperator f, int v)-> f.applyAsInt(f.applyAsInt(v));\nprintln(twice(x->x+3, 1));", "7\n");
    }

    @Test
    public void forEachOverList() {
        expect("import java.util.*;\nList<String> l=ArrayList();\nl.add(\"a\");\nl.add(\"b\");\nfor(s : l){ println(s); }", "a\nb\n");
    }

    @Test
    public void staticFieldsAndMethodsOfJdk() {
        expect("println(Math.max(3,9));\nprintln(Integer.MAX_VALUE);\nprintln(Integer.parseInt(\"42\")+1);", "9\n2147483647\n43\n");
    }

    @Test
    public void stringMethods() {
        expect("String s=\"Hello\";\nprintln(s.length());\nprintln(s.toUpperCase());\nprintln(s.substring(1,3));\nprintln(s.charAt(0));", "5\nHELLO\nel\nH\n");
    }

    @Test
    public void stringBuilder() {
        expect("StringBuilder sb=StringBuilder();\nsb.append(\"a\");\nsb.append(1);\nprintln(sb.toString());", "a1\n");
    }

    @Test
    public void classWithConstructor() {
        expect("class Animal{ String name; init(String n){ name=n; } fun String speak()-> name+\" speaks\"; }\nAnimal a=Animal(\"Rex\");\nprintln(a.speak());", "Rex speaks\n");
    }

    @Test
    public void classWithPrimaryConstructor() {
        expect("class Point(int x,int y){ fun int sum()-> x+y; }\nPoint p=Point(3,4);\nprintln(p.sum());", "7\n");
    }

    @Test
    public void staticMethodsAndFields() {
        expect("class Util{ static fun int twice(int v)-> v*2; static int K=5; }\nprintln(Util.twice(21));\nprintln(Util.K);", "42\n5\n");
    }

    @Test
    public void switchStatement() {
        expect("int x=2;\nswitch(x){ case 1: println(\"one\"); case 2: println(\"two\"); default: println(\"many\"); }", "two\n");
    }

    @Test
    public void exceptionsAreThrownAndCaught() {
        expect("fun int div(int a,int b){ if(b==0) throw IllegalArgumentException(\"zero\"); return a/b; }\n"
                + "try{ println(div(6,3)); println(div(1,0)); }catch(IllegalArgumentException e){ println(e.getMessage()); }", "2\nzero\n");
    }

    @Test
    public void doubleArithmeticAndCasts() {
        expect("double d=7/2;\nprintln(d);\ndouble e=7/2.0;\nprintln(e);\nint i=(int)3.9;\nprintln(i);", "3.0\n3.5\n3\n");
    }

    @Test
    public void mainFunction() {
        expect("fun void main(String[] args){ println(\"in main\"); }", "in main\n");
    }

    @Test
    public void nestedLoopsAndBreak() {
        expect("int c=0;\nfor(int i=0;i<5;i++){ for(int j=0;j<5;j++){ if(j>i) break; c++; } }\nprintln(c);", "15\n");
    }

    @Test
    public void primaryConstructorWithDefaultValue() {
        expect("class Box(int w,int h=1){ fun int area()-> w*h; }\nprintln(Box(3,4).area());\nprintln(Box(5).area());", "12\n5\n");
    }

    @Test
    public void interfaceAndImplementation() {
        expect("@interface class Shape{ fun double area(); }\n"
                + "class Sq : Shape{ double s; init(double s){ this.s=s; } fun double area()-> s*s; }\n"
                + "Shape x=Sq(3.0);\nprintln(x.area());", "9.0\n");
    }

    @Test
    public void interfaceKeyword() {
        expect("interface Greeter{ fun String greet(String n); }\n"
                + "class Polite : Greeter{ fun String greet(String n)-> \"Dear \"+n; }\n"
                + "Greeter g=Polite();\nprintln(g.greet(\"Ana\"));", "Dear Ana\n");
    }

    @Test
    public void twoFilesSamePackage() {
        expectSources("hi Ana\n",
                "class Greeter{ fun String greet(String n)-> \"hi \"+n; }",
                "Greeter g=Greeter();\nprintln(g.greet(\"Ana\"));");
    }

    @Test
    public void twoFilesWithPackages() {
        expectSources("42\n",
                "package org.acme.util;\nclass Maths{ static fun int answer()-> 42; }",
                "import org.acme.util.Maths;\nprintln(Maths.answer());");
    }

    @Test
    public void ownGenericClass() {
        expect("class Box<T>{ T v; init(T v){ this.v=v; } fun T get()-> v; }\nBox<String> b=Box(\"x\");\nprintln(b.get());\nBox<Integer> c(7);\nprintln(c.get()+1);", "x\n8\n");
    }

    @Test
    public void ownGenericFunction() {
        expect("import java.util.*;\nfun <T> T first(List<T> l)-> l.get(0);\nList<String> l=ArrayList();\nl.add(\"q\");\nprintln(first(l));", "q\n");
    }

    @Test
    public void genericClassWithBoundAndTwoParameters() {
        expect("class Pair<A,B extends Number>{ A a; B b; init(A a,B b){ this.a=a; this.b=b; } fun A first()-> a; fun double second()-> b.doubleValue(); }\n"
                + "Pair<String,Integer> p=Pair(\"k\",5);\nprintln(p.first());\nprintln(p.second());", "k\n5.0\n");
    }

    @Test
    public void templateWithStaticTypeAndValue() {
        expect("class Window<T, \\G, int N>{ T last; fun int capacity()-> N; fun String kind()-> \"G\"; fun String named()-> \"G\"; }\n"
                + "Window<String, Long, 5> w();\nprintln(w.capacity());", "5\n");
    }

    @Test
    public void templateInstancesAreDistinctClasses() {
        expect("class Cell<\\G>{ G v; fun String tag()-> \"cell\"; }\n"
                + "Cell<Integer> a();\nCell<String> b();\na.v=7;\nb.v=\"x\";\nprintln(a.v);\nprintln(b.v);\nprintln(a.getClass()==b.getClass());", "7\nx\nfalse\n");
    }

    @Test
    public void templateNameSplicing() {
        expect("class Finder<\\G>{ fun String find\\{G}()-> \"found\"; }\n"
                + "Finder<Customer> f();\nprintln(f.findCustomer());", "found\n");
    }

    @Test
    public void genericMethodReturnTypeIsInferred() {
        expect("import java.util.*;\nfun <T> T first(List<T> l)-> l.get(0);\nList<String> l=ArrayList();\nl.add(\"hello\");\nString s=first(l);\nprintln(s.length());\nprintln(first(l).length());", "5\n5\n");
    }

    @Test
    public void genericMethodWithBound() {
        expect("fun <T extends Comparable<T>> T biggest(T a,T b){ if(a.compareTo(b)>=0) return a; return b; }\nprintln(biggest(3,9));\nprintln(biggest(\"a\",\"b\"));", "9\nb\n");
    }

    @Test
    public void genericMethodInsideGenericClass() {
        expect("class Box<T>{ T v; init(T v){ this.v=v; } fun <R> R apply(java.util.function.Function<T,R> f)-> f.apply(v); }\nBox<Integer> b(20);\nprintln(b.apply(x->x+1));", "21\n");
    }

    @Test
    public void ifExpressionAsFunctionBodyAndValue() {
        expect("fun int sign(int x)-> if(x>0) 1 else if(x<0) -1 else 0;\nprintln(sign(5));\nprintln(sign(-3));\nprintln(sign(0));\nint y=if(sign(2)>0) 10 else 20;\nprintln(y);", "1\n-1\n0\n10\n");
    }

    @Test
    public void ifStatementStillWorks() {
        expect("int x=3;\nif(x>2){ println(\"big\"); } else if(x>1){ println(\"mid\"); } else { println(\"small\"); }", "big\n");
    }

    @Test
    public void ifWithoutParenthesesAsValue() {
        expect("int a=3;\nint x=if a>0 10 else 20;\nprintln(x);\nint y=if a>5 1 else if a>2 2 else 3;\nprintln(y);", "10\n2\n");
    }

    @Test
    public void ifBodyStartingWithAnOperatorToken() {
        expect("int a=3;\nboolean b=true;\nprintln(if a>0 -1 else 2);\nprintln(if b (7) else 8);\nprintln(if a>0 a+1 else a-1);\nprintln(if a>0 a*2 else 0);", "-1\n7\n4\n6\n");
    }

    @Test
    public void ifWithoutParenthesesAsStatement() {
        expect("int a=3;\nif a>2 { println(\"big\"); } else { println(\"small\"); }\nif a>5 { println(\"huge\"); } else if a>1 { println(\"mid\"); } else { println(\"low\"); }", "big\nmid\n");
    }

    private static final String HOOKS = "import java.util.function.*;\nclass Maybe(boolean has){ }\nclass Count(int n){ }\nfun <R> R ifElse(Maybe m, Supplier<R> t, Supplier<R> e){ if(m.has) return t.get(); return e.get(); }\nfun void ifElse(Maybe m, Runnable t, Runnable e){ if(m.has) t.run(); else e.run(); }\nfun <R> R ifElse(Count c, Supplier<R> t, Supplier<R> e){ if(c.n>0) return t.get(); return e.get(); }\n";

    @Test
    public void userDefinedIfForAType() {
        expect(HOOKS + "Maybe yes(true);\nMaybe no(false);\nprintln(if yes \"present\" else \"absent\");\nprintln(if no \"present\" else \"absent\");", "present\nabsent\n");
    }

    @Test
    public void userDefinedIfIsChosenByTheConditionType() {
        expect(HOOKS + "Maybe m(false);\nCount c(3);\nprintln(if m 1 else 2);\nprintln(if c 10 else 20);\nCount z(0);\nprintln(if z 10 else 20);", "2\n10\n20\n");
    }

    @Test
    public void elseIfChainMixesBooleanAndCustomConditions() {
        expect(HOOKS + "Maybe m(true);\nint a=1;\nprintln(if a>5 \"big\" else if m \"maybe\" else \"none\");\nprintln(if m \"first\" else if a>0 \"second\" else \"third\");", "maybe\nfirst\n");
    }

    @Test
    public void userDefinedIfAsStatement() {
        expect(HOOKS + "Maybe m(true);\nif m { println(\"yes\"); } else { println(\"no\"); }\nMaybe n(false);\nif n { println(\"yes\"); } else { println(\"no\"); }", "yes\nno\n");
    }

    @Test
    public void branchesOfAUserDefinedIfAreLazy() {
        expect(HOOKS + "fun int boom(){ println(\"evaluated\"); return 1; }\nMaybe m(false);\nprintln(if m boom() else 2);", "2\n");
    }

    private static final String INLINE_HOOK = "import java.util.function.*;\nclass Maybe(boolean has){ }\n"
            + "@inline fun void ifElse(Maybe m, Runnable t, Runnable e){ if(m.has) t.run(); else e.run(); }\n";

    @Test
    public void inlineConstructKeepsBreakAndMutableCaptures() {
        expect(INLINE_HOOK + "Maybe yes(true);\nint count=0;\nfor(int i=0;i<5;i++){ if yes { count++; if(i==2) break; } else { count=100; } }\nprintln(count);", "3\n");
    }

    @Test
    public void inlineConstructKeepsContinue() {
        expect(INLINE_HOOK + "Maybe no(false);\nint s=0;\nfor(int i=0;i<5;i++){ if no { s+=100; } else { if(i%2==0) continue; s+=i; } }\nprintln(s);", "4\n");
    }

    @Test
    public void inlineConstructKeepsReturnOfTheEnclosingFunction() {
        expect(INLINE_HOOK + "fun int f(Maybe m){ if m { return 1; } else { return 2; } }\nMaybe yes(true);\nMaybe no(false);\nprintln(f(yes));\nprintln(f(no));", "1\n2\n");
    }

    @Test
    public void inlineConstructInAnElseIfChain() {
        expect(INLINE_HOOK + "Maybe no(false);\nMaybe yes(true);\nint a=1;\nint r=0;\nif no { r=1; } else if a>5 { r=2; } else if yes { r=3; } else { r=4; }\nprintln(r);", "3\n");
    }

    @Test
    public void continueSkipsToTheNextIteration() {
        expect("int s=0;\nfor(int i=0;i<6;i++){ if(i%2==0) continue; s+=i; }\nprintln(s);\nint k=0;\nwhile(k<5){ k++; if(k==3) continue; println(k); }", "9\n1\n2\n4\n5\n");
    }

    private static final String RETRY = "@construct fun void retry(int times, Runnable body, Runnable else_){ for(int k=0;k<times;k++){ body.run(); } else_.run(); }\n";

    @Test
    public void userConstructWithAClause() {
        expect(RETRY + "int n=0;\nretry 3 { n+=2; } else { n+=100; }\nprintln(n);", "106\n");
    }

    @Test
    public void userConstructClauseIsOptionalAndHeadMayBeParenthesised() {
        expect(RETRY + "int n=0;\nretry (2) { n++; }\nprintln(n);", "2\n");
    }

    @Test
    public void userConstructBodyCanReturnFromTheEnclosingFunction() {
        expect(RETRY + "fun int firstBig(int[] xs){ int seen=0; retry 1 { for(x : xs){ seen++; if(x>10) return seen; } } return -1; }\nprintln(firstBig([1,2,30,4]));\nprintln(firstBig([1,2]));", "3\n-1\n");
    }

    @Test
    public void userConstructBodyCanBreakAndContinueTheEnclosingLoop() {
        expect(RETRY + "int s=0;\nfor(int i=0;i<10;i++){ retry 1 { if(i%2==0) continue; if(i>6) break; s+=i; } }\nprintln(s);", "9\n");
    }

    @Test
    public void userConstructWithTwoHeadsAndTwoClauses() {
        expect("@construct fun void between(int lo, int hi, Runnable body, Runnable below_, Runnable above_){ int v=lo+hi; if(v<10) below_.run(); else if(v>20) above_.run(); else body.run(); }\n"
                + "between (3, 4) { println(\"mid\"); } below { println(\"low\"); } above { println(\"high\"); }\n"
                + "between (8, 5) { println(\"mid\"); } below { println(\"low\"); } above { println(\"high\"); }\n"
                + "between (30, 1) { println(\"mid\"); } below { println(\"low\"); } above { println(\"high\"); }", "low\nmid\nhigh\n");
    }

    @Test
    public void constructNameCanBeAliased() {
        expect("@construct(\"unless\") fun void unlessImpl(boolean c, Runnable body){ if(!c) body.run(); }\nunless (1>2) { println(\"ran\"); }\nunless (2>1) { println(\"skipped\"); }", "ran\n");
    }

    private static final String FIRST_OR = "@construct fun int firstOr(int fallback, Supplier<Integer> candidate){ int v=candidate.get(); if(v>0) return v; return fallback; }\n";

    @Test
    public void userConstructWithAValueInitialisesAVariable() {
        expect("import java.util.function.*;\n" + FIRST_OR + "int calls=0;\nint a = firstOr 7 { calls++ };\nint b = firstOr 7 { calls + 4 };\nprintln(a);\nprintln(b);\nprintln(calls);", "7\n5\n1\n");
    }

    @Test
    public void userConstructWithAValueWorksInsideAnExpression() {
        expect("import java.util.function.*;\n" + FIRST_OR
                + "int calls=0;\nprintln(firstOr 7 { calls++ } + 1);\nprintln(calls);", "8\n1\n");
    }

    @Test
    public void tryExpressionWorksNestedInLargerExpressions() {
        expect("@dialect prelude;\nprintln(1 + (try Integer.parseInt(\"12\") catch 0));\n"
                + "println(try Integer.parseInt(\"zz\") catch 5);", "13\n5\n");
    }

    @Test
    public void userConstructWithAValueCanBeAssigned() {
        expect("import java.util.function.*;\n" + FIRST_OR + "int r=0;\nr = firstOr 9 { 3 };\nprintln(r);", "3\n");
    }

    @Test
    public void forExpressionMapsToAList() {
        expect("import java.util.*;\nList<Integer> xs = [1,2,3];\nvar ys = for(x : xs) -> x*2;\nprintln(ys.size());\nprintln(ys.get(2));", "3\n6\n");
    }

    @Test
    public void forExpressionYieldsFlatAcrossNestedLoops() {
        expect("import java.util.*;\nList<Integer> xs = [1,2,3];\nList<Integer> ws = [10,20];\nvar zs = for(x : xs) -> { for(w : ws) { yield x*w; } };\nprintln(zs.size());\nprintln(zs.get(5));\nList<String> ss = for(x : xs) -> { yield \"a\" + x; yield \"b\" + x; };\nprintln(ss.get(3));", "6\n60\nb2\n");
    }

    @Test
    public void forExpressionWorksInsideLargerExpressions() {
        expect("@dialect prelude;\nprintln(for (x : [1, 2]) -> x * 2);\n"
                + "var Int n = List.of(for (x : [1, 2]) -> x * 2).size();\nprintln(n);",
                "[2,4]\n1\n");
    }

    @Test
    public void forExpressionDistinguishesFlatAndNestedBinders() {
        expect("@dialect prelude;\nvar List<Int> a = [1, 2];\nvar List<Int> b = [10, 20];\n"
                + "println(for (x : a, y : b) -> x * y);\n"
                + "println(for (x : a) -> for (y : b) -> x * y);",
                "[10,20,20,40]\n[[10,20],[20,40]]\n");
    }

    @Test
    public void forExpressionSupportsSeveralIterableBinders() {
        expect("@dialect prelude;\nimport java.util.*;\nvar List<Int> xs = [1, 2];\nvar List<Int> ys = [10, 20];\n"
                + "var zs = for (x : xs, y : ys; x + y > 12) -> x * y;\nprintln(zs);",
                "[20,40]\n");
    }

    @Test
    public void forExpressionBlockCanEndWithItsLastExpression() {
        expect("@dialect prelude;\nimport java.util.*;\nvar List<Int> xs = [1, 2, 3];\n"
                + "var ys = for (x : xs) -> { x * 2 };\n"
                + "var zs = for (x : xs) -> { var Int k = x + 1; k * 10 };\n"
                + "println(ys);\nprintln(zs);",
                "[2,4,6]\n[20,30,40]\n");
    }

    @Test
    public void forExpressionSplicesYieldedCollections() {
        expect("import java.util.*;\nList<Integer> xs = [1,2];\nList<Integer> ys = [10,20];\n"
                + "var zs = for(x : xs) -> { yield *ys; yield x; };\nprintln(zs);\n"
                + "int[] arr = [7,8];\nvar ws = for(x : xs) -> { yield *arr; };\nprintln(ws);\n"
                + "var ss = for(x : xs) -> { yield *\"ab\"; };\nprintln(ss);",
                "[10,20,1,10,20,2]\n[7,8,7,8]\n[a,b,a,b]\n");
    }

    @Test
    public void yieldCannotCrossALambdaBoundary() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\n"
                + "Supplier<List<Int>> f = () -> { var ys = for (x : [1, 2]) -> { yield x * 2; }; return ys; };\nprintln(f.get());",
                "[2,4]\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\nvar ys = for (x : [1, 2]) -> { var f = () -> { yield x; }; f(); };\nprintln(ys);");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-YIELD-LAMBDA"), r.errors);
    }

    @Test
    public void forExpressionRejectsMixingYieldAndLastExpression() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\nvar ys = for (x : [1, 2]) -> { yield x; x * 2 };\nprintln(ys);");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-YIELD-MIX"), r.errors);
        expect("@dialect prelude;\nimport java.util.*;\nvar ys = for (x : [1, 2]) -> { yield x; yield x * 2; };\nprintln(ys);",
                "[1,2,2,4]\n");
    }

    @Test
    public void forExpressionUsesCustomForEachHook() {
        String head = "@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\n"
                + "type Countdown(Int from) { }\n"
                + "fun void forEach(Countdown c, Consumer<Integer> body) { for (Int i = c.from; i > 0; i--) { body.accept(i); } }\n";
        expect(head + "var ys = for (x : Countdown(3)) -> x * 2;\nprintln(ys);", "[6,4,2]\n");
    }

    @Test
    public void forExpressionSpliceRequiresACollection() {
        RunHelper.Result r = RunHelper.run("int z = 0;\nvar ys = for(x : [1,2]) -> { yield *5; };\nprintln(ys);");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("yield * requires an array or collection"), r.errors);
    }

    private static final String SUM = "import java.util.function.*;\n"
            + "@quantifier fun int sum(Iterable<Integer> d, Function<Integer,Integer> f){ int s=0; for(x : d){ s=s+f.apply(x); } return s; }\n"
            + "@quantifier fun int sum(Iterable<Integer> d, Predicate<Integer> c, Function<Integer,Integer> f){ int s=0; for(x : d){ if(c.test(x)) s=s+f.apply(x); } return s; }\n";

    @Test
    public void quantifierSumsOverARange() {
        expect(SUM + "int n = 5;\nprintln(sum(i : 1..n) -> i*i);", "55\n");
    }

    @Test
    public void quantifierHasAConditionAndNestedBinders() {
        expect(SUM + "println(sum(i : 1..4 if i % 2 == 0) -> i);\nprintln(sum(i : 1..4, j : 1..4) -> i*j);", "6\n100\n");
    }

    @Test
    public void methodReferencesWorkInGenericChains() {
        expect("@dialect prelude;\nimport java.util.*;\n"
                + "var words = new ArrayList<String>(List.of(\"bbb\", \"a\", \"cc\"));\n"
                + "words.sort(Comparator.comparing(String::length));\n"
                + "println(words);\n"
                + "println(words.stream().map(String::toUpperCase).toList());",
                "[a,cc,bbb]\n[A,CC,BBB]\n");
    }

    @Test
    public void quantifierEmptyDomainsUseTheirIdentities() {
        String q = "@dialect prelude;\nimport java.util.function.*;\n"
                + "@quantifier fun Int sum(Iterable<Int> d, Function<Int,Int> f) { Int s=0; for (x : d) { s += f.apply(x); } return s; }\n"
                + "@quantifier fun Int prod(Iterable<Int> d, Function<Int,Int> f) { Int s=1; for (x : d) { s *= f.apply(x); } return s; }\n"
                + "@quantifier fun Bool forall(Iterable<Int> d, Predicate<Int> p) { for (x : d) { if (!p.test(x)) return false; } return true; }\n"
                + "@quantifier fun Bool exists(Iterable<Int> d, Predicate<Int> p) { for (x : d) { if (p.test(x)) return true; } return false; }\n";
        expect(q + "println(sum(i : 3..1) -> i);\nprintln(prod(i : 3..1) -> i);\n"
                + "println(forall(i : 3..1) -> i > 0);\nprintln(exists(i : 3..1) -> i > 0);",
                "0\n1\ntrue\nfalse\n");
    }

    @Test
    public void descendingRangesNeedNegativeByStep() {
        expect("@dialect prelude;\nvar Int c = 0;\nfor (i : 3..1) { c++; }\n"
                + "println(c);\nfor (i : 3..1 by -1) { print(i); }\nprintln();",
                "0\n321\n");
    }

    @Test
    public void quantifierOptionsPassExtraArguments() {
        String q = "@dialect prelude;\nimport java.util.function.*;\n"
                + "@quantifier fun Int sum(Iterable<Int> d, Function<Int,Int> f, Int scale) { Int s=0; for(x : d){ s=s+f.apply(x); } return s*scale; }\n"
                + "@quantifier fun Int sum(Iterable<Int> d, Function<Int,Int> f) { Int s=0; for(x : d){ s=s+f.apply(x); } return s; }\n";
        expect(q + "println(sum(i : 1..3; scale = 10) -> i);\n"
                + "println(sum(i : 1..2, j : 1..2; scale = 5) -> i * j);",
                "60\n45\n");
    }

    @Test
    public void quantifierLaterBindersSeeEarlierOnes() {
        expect(SUM + "println(sum(i : 1..3, j : 1..i) -> i * j);\n"
                + "println(sum(i : 1..4, j : 1..4 if j <= i) -> i * j);", "25\n65\n");
    }

    @Test
    public void quantifierCanBeAliasedAndReturnABoolean() {
        expect("import java.util.function.*;\n@quantifier(\"forall\") fun boolean allOf(Iterable<Integer> d, Predicate<Integer> p){ for(x : d){ if(!p.test(x)) return false; } return true; }\nprintln(forall(i : 1..5) -> i > 0);\nprintln(forall(i : 1..5) -> i > 1);", "true\nfalse\n");
    }

    @Test
    public void quantifierTypedBindersUseTheDomainElementType() {
        expect("@dialect prelude;\nimport java.util.function.*;\n"
                + "@quantifier fun Int sum(Iterable<Integer> d, Function<Integer,Integer> f){ Int s=0; for(x : d){ s=s+f.apply(x); } return s; }\n"
                + "println(sum(Int i : 1..4) -> i);",
                "10\n");
    }

    @Test
    public void quantifierDeclaredBinderTypeMustAcceptTheDomainElement() {
        String q = "@dialect prelude;\nimport java.util.function.*;\n"
                + "@quantifier fun Int sum(Iterable<Integer> d, Function<Integer,Integer> f){ Int s=0; for(x : d){ s=s+f.apply(x); } return s; }\n";
        expect(q + "println(sum(Int i : 1..4) -> i);\nprintln(sum(Long i : 1..4) -> i.intValue());", "10\n10\n");
        RunHelper.Result r = RunHelper.run(q + "println(sum(String i : 1..4) -> i.length());");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-QUANTIFIER-BINDER-TYPE"), r.errors);
    }

    @Test
    public void quantifierGlyphsUseTheirAsciiAliases() {
        expect("@dialect prelude;\nimport java.util.function.*;\n"
                + "@quantifier fun Int sum(Iterable<Integer> d, Function<Integer,Integer> f){ Int s=0; for(x : d){ s=s+f.apply(x); } return s; }\n"
                + "@quantifier(\"prod\") fun Int product(Iterable<Integer> d, Function<Integer,Integer> f){ Int s=1; for(x : d){ s=s*f.apply(x); } return s; }\n"
                + "@quantifier(\"forall\") fun Bool allOf(Iterable<Integer> d, Predicate<Integer> p){ for(x : d){ if(!p.test(x)) return false; } return true; }\n"
                + "println(∑(i : 1..4) -> i * i);\nprintln(∏(i : 1..4) -> i);\nprintln(∀(i : 1..4) -> i > 0);",
                "30\n24\ntrue\n");
    }

    @Test
    public void multipleIterableBindersSupportAFilter() {
        expect("@dialect prelude;\nimport java.util.*;\nvar List<Int> xs = [1, 2];\nvar List<Int> ys = [10, 20];\n"
                + "var Int s = 0;\nfor (x : xs, y : ys; x + y > 12) { s += x * y; }\nprintln(s);", "60\n");
    }

    @Test
    public void compoundAssignmentUnboxesTheRightSide() {
        expect("import java.util.*;\nList<Integer> xs=[1,2,3];\nint s=0;\nfor(x : xs){ s+=x; }\nInteger b=10;\ns*=b;\nprintln(s);", "60\n");
    }

    private static final String BUDGET = "import java.util.function.*;\nclass Budget(int left){ fun boolean spend(){ if(left<=0) return false; left=left-1; return true; } }\n";

    @Test
    public void whileIsRedefinableByConditionType() {
        expect(BUDGET + "fun void whileDo(Supplier<Budget> c, Runnable body){ Budget b=c.get(); while(b.spend()){ body.run(); } }\nint n=0;\nBudget b = Budget(3);\nwhile b { n=n+1; }\nprintln(n);", "3\n");
    }

    @Test
    public void inlineWhileKeepsBreakContinueAndDoesNotCaptureNames() {
        expect(BUDGET + "@inline fun void whileDo(Supplier<Budget> c, Runnable body){ Budget b=c.get(); while(b.spend()){ body.run(); } }\n"
                + "fun int run(){ int n=0; int k=0; Budget b = Budget(10); while b { k=k+1; if(k==2) continue; if(k==5) break; n=n+1; } return n*10+k; }\nprintln(run());", "35\n");
    }

    @Test
    public void forIsRedefinableByDomainType() {
        expect("import java.util.function.*;\nclass Countdown(int from){ }\nfun void forEach(Countdown c, Consumer<Integer> body){ for(int i=c.from;i>0;i--){ body.accept(i); } }\nint s=0;\nCountdown cd = Countdown(4);\nfor(x : cd) { s = s + x; }\nprintln(s);", "10\n");
    }

    @Test
    public void inlineForKeepsBreakAndContinue() {
        expect("import java.util.function.*;\nclass Countdown(int from){ }\n@inline fun void forEach(Countdown c, Consumer<Integer> body){ for(int i=c.from;i>0;i--){ body.accept(i); } }\n"
                + "fun int run(){ int s=0; int i=100; Countdown cd = Countdown(6); for(x : cd) { if(x==5) continue; if(x==2) break; s = s + x; } return s*1000+i; }\nprintln(run());", "13100\n");
    }

    @Test
    public void tupleDestructuringAndGlobalListsWork() {
        expect("fun Tuple<int,int> m() -> (1,2);\nfun Tuple<int,int> n() -> (3,4);\nfun Tuple<int,Tuple<int,int>> p() -> (1,(2,3));\nint d,e;\n(d,e)=m();\nvar (f,g)=n();\nvar (v1,(v2,v3))=p();\nprintln(d+e+f+g+v1+v2+v3);", "16\n");
    }

    @Test
    public void severalDestructuringsInOneMethodAndClassCallsTopLevelFunction() {
        expect("fun Tuple<int,int> n() -> (3,4);\nfun int f(){ var (a,b)=n(); var (c,d)=n(); return a+b+c+d; }\nclass K { fun int g(){ return f()+1; } }\nprintln(f());\nprintln(K().g());", "14\n15\n");
    }

    @Test
    public void tryCatchIsAnExpression() {
        expect("String s = \"12\";\nint a = try Integer.parseInt(s) catch 0;\nint b = try Integer.parseInt(\"zz\") catch -1;\nint c = try Integer.parseInt(\"zz\") catch(NumberFormatException e) 7 catch(RuntimeException) 8;\nprintln(a);\nprintln(b);\nprintln(c);", "12\n-1\n7\n");
    }

    @Test
    public void rangesAsArraysAndArraySelectors() {
        expect("int[10] arr((i)->2*i);\nint[] a1=3..9;\nint[] arr2=arr[3..9];\nprintln(a1.length);\nprintln(arr2[0]);\narr2[3..5]=arr[1..5];\nprintln(arr2[3]);\nprintln(arr2[5]);\nprintln(arr2[6]);\narr2[(i)->i%2==0]=arr[1..4];\nprintln(arr2[0]);\nprintln(arr2[2]);", "7\n6\n2\n6\n18\n2\n4\n");
    }

    @Test
    public void varTypeIsInferredThroughALaterFunction() {
        expect("var h=m(3);\nfun m(int x)-> x+1;\nvar g=f(h);\nfun f(int x)-> x*2;\nprintln(h);\nprintln(g);", "4\n8\n");
    }

    @Test
    public void elseAfterReturnAndOwnMethodCallsAndReturnedForExpression() {
        expect("class S { fun double total() -> 2.5;\n fun double a() -> total()+1;\n fun java.util.List<Integer> twice(java.util.List<Integer> xs) -> for(x : xs) -> x*2; }\n"
                + "fun String g(double t){ if t > 1000 return \"big\"; else if(t > 100) return \"medium\"; else return \"small\"; }\n"
                + "println(S().a());\nprintln(g(500));\nprintln(g(5));\njava.util.List<Integer> xs=[1,2,3];\nprintln(S().twice(xs).get(2));", "3.5\nmedium\nsmall\n6\n");
    }

    @Test
    public void genericPrimaryConstructorAndSuperCall() {
        expect("class Box<T>(T value, String error) { fun T get() -> value; }\nBox<String> b = Box(\"x\", null);\nprintln(b.get());\n"
                + "abstract class Base { String name; init(String name) { this.name = name; } }\nclass Derived : Base { init() { super(\"d\"); println(name); } }\nDerived();", "x\nd\n");
    }

    @Test
    public void enumsWithConstantsMembersAndSwitch() {
        expect("enum Level(String label, int weight) {\n    LOW(\"low\", 1), HIGH(\"high\", 9);\n    fun String show() -> label + \":\" + weight;\n}\n"
                + "println(Level.HIGH.show());\nprintln(Level.valueOf(\"LOW\").label);\nprintln(Level.values().length);\nprintln(Level.HIGH.ordinal());\n"
                + "fun int w(Level x) { switch(x) { case LOW: return 10; default: return 20; } }\n"
                + "println(w(Level.LOW) + w(Level.HIGH));\n"
                + "Level l = Level.HIGH;\nswitch(l) { case LOW: println(\"is low\"); break; case HIGH: println(\"is high\"); break; }",
                "high:9\nlow\n2\n1\n30\nis high\n");
    }

    @Test
    public void interfaceMethodWithABodyIsADefaultMethod() {
        expect("interface Taxed { fun double rate(); fun double tax(double a) -> a * rate(); }\nclass E : Taxed { fun double rate() -> 0.5; }\nprintln(E().tax(10));", "5.0\n");
    }

    @Test
    public void userExceptionExtendingAJdkClassCanBeThrownAndCaught() {
        expect("class UE : RuntimeException { init(String m) { super(m); } }\nfun void f() { throw UE(\"x\"); }\ntry { f(); } catch(UE e) { println(e.getMessage()); } finally { println(\"done\"); }", "x\ndone\n");
    }

    @Test
    public void genericVarargsAndNestedClassesInTypes() {
        expect("import java.util.*;\nprintln(Arrays.asList(\"a\",\"bb\").get(1).length());\nMap<String,Integer> m = TreeMap();\nm.put(\"k\", 3);\nfor(e : m.entrySet()) { println(e.getKey() + e.getValue()); }", "2\nk3\n");
    }

    @Test
    public void tupleForTargetIteratesEachComponentOfATupleOfIterables() {
        expect("@dialect prelude;\nimport java.util.*;\n"
                + "fun Tuple<List<Int>, List<String>> zipped() -> (List.of(1, 2), List.of(\"a\", \"b\"));\n"
                + "for ((x, y) : zipped()) { println(\"\" + x + y); }",
                "1a\n1b\n2a\n2b\n");
    }

    @Test
    public void tupleForTargetIteratesACollectionOfTuples() {
        expect("@dialect prelude;\nimport java.util.*;\n"
                + "fun Tuple<Int, String> p(Int a, String b) -> (a, b);\n"
                + "var List<Tuple<Int, String>> ps = [p(1, \"a\"), p(2, \"b\")];\n"
                + "for ((x, y) : ps) { println(\"\" + x + y); }",
                "1a\n2b\n");
    }

    @Test
    public void forAcceptsNoParenthesesInCStyleAndIterableHeads() {
        expect("@dialect prelude;\nvar Int j = 0;\nfor j = 0; j < 3; j++ { println(\"j=\" + j); }\n"
                + "var List<Int> xs = [4, 5];\nvar Int s = 0;\nfor x : xs { s += x; }\nfor x : xs println(x);\nprintln(\"s=\" + s);",
                "j=0\nj=1\nj=2\n4\n5\ns=9\n");
    }

    @Test
    public void forExpressionWithoutParenthesesWorks() {
        expect("@dialect prelude;\nimport java.util.*;\nvar List<Int> xs = [1, 2, 3];\n"
                + "var ys = for x : xs -> x * 2;\nprintln(ys);", "[2,4,6]\n");
    }

    @Test
    public void expressionBodyOfAForEachLoopIsAStatement() {
        expect("import java.util.*;\nList<String> l = ArrayList();\nl.add(\"a\");\nl.add(\"bb\");\nint n=0;\nfor(e : l) n++;\nprintln(n);", "2\n");
    }

    @Test
    public void wildcardTypesInProjectSignaturesAndLocals() {
        expect("import java.util.*;\nfun int f(Iterable<? extends CharSequence> x){ int n=0; for(e : x) n++; return n; }\nfun int g(List<?> x){ return x.size(); }\nfun void fill(List<? super Integer> x){ x.add(7); }\n"
                + "List<String> l = ArrayList();\nl.add(\"a\");\nl.add(\"bb\");\nList<Number> nums = ArrayList();\nfill(nums);\nList<? extends CharSequence> any = l;\n"
                + "println(f(l));\nprintln(g(l));\nprintln(nums.get(0));\nprintln(any.size());", "2\n2\n7\n2\n");
    }

    @Test
    public void switchIsRedefinableByTheSubjectType() {
        expect("class Shape(String kind, double size) { }\nfun boolean caseOf(Shape s, String kind) -> s.kind == kind;\nfun boolean caseOf(Shape s, double min) -> s.size >= min;\n"
                + "fun String describe(Shape s) { switch(s) { case \"circle\": return \"round\"; case \"square\"|\"cube\": return \"boxy\"; case 100.0: return \"huge\"; default: return \"unknown\"; } }\n"
                + "println(describe(Shape(\"circle\", 1)));\nprintln(describe(Shape(\"cube\", 2)));\nprintln(describe(Shape(\"tri\", 500)));\nprintln(describe(Shape(\"tri\", 3)));",
                "round\nboxy\nhuge\nunknown\n");
    }

    @Test
    public void tryResourceIsRedefinableAndAutoCloseableStillWorks() {
        expect("import java.util.function.*;\nclass Handle(String name) { }\nfun void using(Handle h, Consumer<Handle> body) { println(\"open \" + h.name); body.accept(h); println(\"close \" + h.name); }\n"
                + "try (h = Handle(\"x\")) { println(h.name); }\n"
                + "class Door(String name) : AutoCloseable { fun void close() { println(\"closed \" + name); } }\n"
                + "try (d = Door(\"d1\")) { println(\"inside \" + d.name); } finally { println(\"fin\"); }",
                "open x\nx\nclose x\ninside d1\nclosed d1\nfin\n");
    }

    @Test
    public void inlineTryResourceKeepsReturn() {
        expect("import java.util.function.*;\nclass Handle(String name) { }\n@inline fun void using(Handle h, Consumer<Handle> body) { println(\"open\"); body.accept(h); println(\"close\"); }\n"
                + "fun int f() { try (h = Handle(\"x\")) { if(h.name == \"x\") return 7; } return 1; }\nprintln(f());", "open\n7\n");
    }

    @Test
    public void streamsCollectAndFunctionalComposition() {
        expect("import java.util.*;\nimport java.util.function.*;\nimport java.util.stream.*;\nList<String> l = ArrayList();\nl.add(\"a\");\nList<String> r = l.stream().map(x -> x + \"!\").collect(Collectors.toList());\nprintln(r.get(0));\n"
                + "Function<Integer,Integer> twice = x -> x * 2;\nFunction<Integer,Integer> both = twice.andThen(x -> x + 1);\nprintln(both.apply(5));", "a!\n11\n");
    }

    @Test
    public void blockLambdaWithReturnIsACallableAndTopLevelMayThrowChecked() {
        expect("import java.util.*;\nimport java.util.concurrent.*;\nExecutorService pool = Executors.newFixedThreadPool(2);\nFuture<Integer> f = pool.submit(() -> { return 21 * 2; });\nprintln(f.get());\npool.shutdown();", "42\n");
    }

    @Test
    public void lambdaOfANestedGenericCallTakesItsParameterFromTheOuterCall() {
        expect("import java.util.*;\nimport java.util.stream.*;\nclass Job(String name, int cost) { }\nList<Job> jobs = ArrayList();\njobs.add(Job(\"b\", 70));\njobs.add(Job(\"a\", 30));\njobs.add(Job(\"c\", 10));\n"
                + "println(jobs.stream().max(Comparator.comparingInt(j -> j.cost)).get().name);\n"
                + "println(jobs.stream().sorted(Comparator.comparing(j -> j.name)).collect(Collectors.toList()).get(0).name);\n"
                + "Collections.sort(jobs, Comparator.comparing(j -> j.name));\nprintln(jobs.get(2).name);", "b\na\nc\n");
    }

    @Test
    public void genericClassReferringToItselfAndToAnotherGenericClass() {
        expect("class Node<T>(T value, Node<T> next) { }\nclass Holder<T> { Node<T> head = null; fun void set(Node<T> n){ head = n; } fun T get() -> head.value; }\n"
                + "Holder<String> h = Holder();\nh.set(Node(\"z\", null));\nprintln(h.get());", "z\n");
    }

    @Test
    public void projectClassBeatsAnOnDemandImportOfTheSameName() {
        expect("import java.util.*;\nclass Stack<T> { List<T> items = ArrayList(); fun void push(T v) { items.add(v); } fun int size() -> items.size(); fun boolean isEmpty() -> items.isEmpty(); }\n"
                + "Stack<String> s = Stack();\ns.push(\"a\");\nprintln(s.size());\nprintln(s.isEmpty());", "1\nfalse\n");
    }

    @Test
    public void dialectV1HeadsConstructorsAndVarDeclarations() {
        expect("@dialect prelude;\nimport java.util.*;\n@interface type Priced { fun Int price(); }\n"
                + "type Product(String name, Int cents) : Priced {\n    var Int stock = 5;\n    fun this(String name) -> this(name, 100);\n    fun Int price() -> cents;\n    fun Bool inStock(Int qty) -> stock >= qty;\n}\n"
                + "var Product p(\"pen\");\nvar Int total = p.price() * 3, extra = 2;\nvar List<Int> xs = ArrayList();\nxs.add(7);\n"
                + "println(p.name + \" \" + total + \" \" + extra + \" \" + p.inStock(2) + \" \" + xs.get(0));", "pen 300 2 true 7\n");
    }

    @Test
    public void dialectV1OperatorDeclarations() {
        expect("@dialect prelude;\n@value type Money(Long cents) {\n    def op Money (this + Money) { return Money(cents + value.cents); }\n    def op Money (this * Int) -> Money(cents * value);\n"
                + "    def op Bool (this < Money other) -> cents < other.cents;\n    def op Money (-this) -> Money(-cents);\n    fun String toString() -> \"\" + cents;\n}\n"
                + "var Money a = Money(500);\nvar Money b = Money(250);\nprintln(a + b);\nprintln(a * 2);\nprintln(b < a);\nprintln(-a);", "750\n1000\ntrue\n-500\n");
    }

    @Test
    public void dialectV1TypeAliasIsTheTargetType() {
        expect("@dialect prelude;\nimport java.util.*;\n@export type Names = List<String>;\ntype Count = Int;\n"
                + "fun Count size(Names xs) -> xs.size();\nvar Names ns = ArrayList();\nns.add(\"a\");\nns.add(\"b\");\nprintln(size(ns));", "2\n");
    }

    @Test
    public void dialectV1ValueClassComparesFields() {
        expect("@dialect prelude;\n@value type P(Int x, String n) { }\n@value type Q(Int y);\n"
                + "var P a = P(1, \"a\");\nvar P b = P(1, \"a\");\nprintln(a.equals(b));\nprintln(a.hashCode() == b.hashCode());\nprintln(a.equals(P(2, \"a\")));\nprintln(Q(3).equals(Q(3)));", "true\ntrue\nfalse\ntrue\n");
    }

    @Test
    public void dialectV1DefaultParametersBecomeOverloads() {
        expect("@dialect prelude;\ntype A(Int base) {\n    var Int n = 0;\n    fun this() -> this(10);\n"
                + "    @static fun Int sum(Int a, Int b = 2, Int c = 3) -> a + b + c;\n    fun Void bump(Int by = 1) { n += by; }\n}\n"
                + "var A a = A();\na.bump();\na.bump(5);\nprintln(a.n + \" \" + A.sum(1) + \" \" + A.sum(1, 1) + \" \" + A.sum(1, 1, 1));", "6 6 5 3\n");
    }

    @Test
    public void compoundMinusAssignOnMember() {
        expect("class P(int stock) { }\nP p = P(5);\np.stock -= 2;\nprintln(p.stock);", "3\n");
    }

    @Test
    public void dialectV1MethodReferences() {
        expect("@dialect prelude;\nimport java.util.*;\ntype O(Int c) {\n    fun Int total() -> c;\n    fun O plus(O o) -> O(c + o.c);\n    @static fun Int dbl(Int x) -> x * 2;\n}\n"
                + "var List<O> l = List.of(O(1), O(2), O(3));\nprintln(l.stream().map(O::total).reduce(0, Integer::sum));\n"
                + "println(l.stream().reduce(O(0), O::plus).c);\nprintln(l.stream().map(O::total).map(O::dbl).toList());\nprintln(l.stream().map(O::total).map(String::valueOf).toList());",
                "6\n6\n[2,4,6]\n[1,2,3]\n");
    }

    @Test
    public void dialectV1ReceiverLambdasAndInitializerBlocks() {
        expect("@dialect prelude;\nimport java.util.*;\ntype Rb(@final String title) {\n    @private var List<String> rows = ArrayList();\n"
                + "    fun void row(String label, Int v) { rows.add(label + \"=\" + v); }\n    fun void section(String name, Rb.() -> void body) { rows.add(name + \":\"); this.body(); }\n"
                + "    fun String build() -> title + \" \" + String.join(\",\", rows);\n}\n"
                + "fun String report(String title, Rb.() -> void body) {\n    var b = Rb(title);\n    b.body();\n    return b.build();\n}\n"
                + "type Box(Int n) { var Int total = 0; fun void add(Int k) { total += k; } }\n"
                + "println(report(\"Q\") {\n    section(\"S\") {\n        row(\"a\", 1);\n    }\n    row(\"b\", 2);\n});\n"
                + "var Box bx(1) { add(2); add(3); }\nprintln(bx.total);", "Q S:,a=1,b=2\n5\n");
    }

    @Test
    public void dialectV1PrefixedLiteralsAndDynamicCall() {
        expect("@dialect prelude;\nvar Object x = d\"2026-12-23\";\nprintln(t\"10:30\".getHour());\nprintln(x.#(\"get\" + \"Year\")());\nprintln(x.#(\"plusDays\")(1));",
                "10\n2026\n2026-12-24\n");
    }

    @Test
    public void dialectV1RangeStepAndCount() {
        expect("@dialect prelude;\nvar Int step = 4;\nfor (i : 0..<12 step 3) { println(i); }\nfor (i : 1..9 count 3) { println(i); }\nprintln(step + 1);", "0\n3\n6\n9\n1\n5\n9\n5\n");
    }

    @Test
    public void dialectV1RangeBySupportsDirectionAndPrecedence() {
        expect("@dialect prelude;\nvar Int by = 4;\n"
                + "for (i : 0..<12 by 3) { println(i); }\n"
                + "for (i : 9..1 by -1) { println(i); }\n"
                + "var Int n = 5;\nvar Int[] a = 0..n-1 by 2;\n"
                + "println(java.util.Arrays.toString(a));\nprintln(by + 1);",
                "0\n3\n6\n9\n9\n8\n7\n6\n5\n4\n3\n2\n1\n[0, 2, 4]\n5\n");
        expect("@dialect prelude;\nvar Int c = 0;\nfor (i : 1..5 by -2) { c++; }\nfor (j : 5..1 by 2) { c++; }\nprintln(c);",
                "0\n");
        RunHelper.Result zero = RunHelper.run("@dialect prelude;\nvar Int s = 0;\nfor (i : 1..5 by 0) { s += i; }\nprintln(s);");
        Assertions.assertFalse(zero.ok(), zero.toString());
    }

    @Test
    public void quantifierDomainAcceptsByRanges() {
        String v1 = "@dialect prelude;\nimport java.util.function.*;\n"
                + "@quantifier fun Int sum(Iterable<Int> d, Function<Int,Int> f){ Int s=0; for (Int x : d) { s=s+f.apply(x); } return s; }\n";
        expect(v1 + "println(sum(i : 0..9 by 2) -> i);\nprintln(sum(i : 5..1 by -1) -> i);", "20\n15\n");
    }

    @Test
    public void dialectV1TypePatternsGuardsAndSubjectlessSwitch() {
        expect("@dialect prelude;\nfun String f(Object o) {\n  return switch (o) { case is String s -> \"str \" + s; case is Integer n if n > 3 -> \"big \" + n; case is Integer n -> \"small \" + n; default -> \"other\"; };\n}\n"
                + "println(f(\"a\")); println(f(9)); println(f(1)); println(f(2.5));\n"
                + "var Int x = 7;\nvar String r = switch { if x > 9 -> \"huge\"; if x > 5 -> \"gt\"; default -> \"le\"; };\nprintln(r);\n"
                + "var Object p = \"abc\";\nif (p is String s) { println(s.length()); }\nif !(p is Integer n) { println(\"not int\"); }",
                "str a\nbig 9\nsmall 1\nother\ngt\n3\nnot int\n");
    }

    @Test
    public void dialectV1PrimaryConstructorsTemplatesAndChains() {
        expect("@dialect prelude;\n@abstract type E(@final String id) { fun String toString() -> \"E#\" + id; }\ntype P(String id, @final String name, var Int n = 5) : E(id);\n"
                + "var P p = P(\"a\", \"b\");\nprintln(p);\nprintln(p.name + p.n);\n"
                + "var Int[] a = [1,2,3,4,5];\nprintln(a[$ - 1]);\nprintln(a[2..].sum());\nprintln($\"last ${a[$ - 1]}\");\nvar Int r = 5;\nif 0 < r <= 10 { println(\"in\"); }\n"
                + "var String z = null;\nprintln(z?.length() ?? 0);\nprintln($\"${1857L}\");",
                "E#a\nb5\n5\n12\nlast 5\nin\n0\n1857\n");
    }

    @Test
    public void dialectV1OpenEnumExtension() {
        expectSources("A A\nB B\nC C\nD D\n",
                "@dialect prelude;\n@open @enum type St(String label) {\n    A(\"a\"), B(\"b\");\n    fun String show() -> label.toUpperCase();\n}\n",
                "@dialect prelude;\n@enum type St += { C(\"c\"), D(\"d\") }\nfor (s : St.values()) { println(s.name() + \" \" + s.show()); }\n");
    }

    @Test
    public void openEnumsRejectOrdinalAndNeedSwitchDefault() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\n@open @enum type St(String label) { A(\"a\"), B(\"b\"); }\nprintln(St.A.ordinal());\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-OPEN-ENUM"), r.errors);
        r = RunHelper.run("@dialect prelude;\n@open @enum type St(String label) { A(\"a\"), B(\"b\"); fun Int f() -> switch (this) { case A -> 1; case B -> 2; }; }\nprintln(St.A.f());\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NO-DEFAULT"), r.errors);
        expect("@dialect prelude;\n@open @enum type St(String label) { A(\"a\"), B(\"b\"); fun Int f() -> switch (this) { case A -> 1; case B -> 2; default -> 0; }; }\nprintln(St.A.f());", "1\n");
    }

    @Test
    public void dialectV1ClosedEnumCannotBeExtended() {
        RunHelper.Result r = RunHelper.runSources(
                "@dialect prelude;\n@enum type St(String label) {\n    A(\"a\");\n}\n",
                "@dialect prelude;\n@enum type St += { C(\"c\") }\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
    }

    private static final String CONTRACT_HEAD = "@dialect prelude;\ndef role Domain = extends Entity;\ndef role Storage = named \"*Repo\";\n"
            + "def contract Shop {\n    Domain  may use only (Domain, Plain) because \"the domain must not know storage\";\n    Storage may use only (Domain, Storage, Plain);\n}\n"
            + "@abstract type Entity(@final String id);\ntype Customer(String id) : Entity(id);\n"
            + "type CustomerRepo { fun Customer find() -> Customer(\"x\"); }\n";

    @Test
    public void dialectV1ContractAcceptsTheAllowedDirection() {
        expect(CONTRACT_HEAD + "type Order(String id) : Entity(id) { fun String who(Customer c) -> c.id; }\nprintln(CustomerRepo().find().id);", "x\n");
    }

    @Test
    public void dialectV1ContractRejectsADomainClassUsingStorage() {
        RunHelper.Result r = RunHelper.run(CONTRACT_HEAD + "type Order(String id) : Entity(id) { fun Void go(CustomerRepo r) { } }\nprintln(1);");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-CONTRACT") && r.errors.contains("Order"), r.errors);
    }

    @Test
    public void dialectV1ContractWaiverIsAcceptedForTheDeclarationItMarks() {
        expect(CONTRACT_HEAD + "@allow(Shop, \"legacy\", until = d\"2027-01-01\")\ntype Order(String id) : Entity(id) { fun Void go(CustomerRepo r) { } }\nprintln(2);", "2\n");
    }

    @Test
    public void dialectV1PostfixAroundAndMixfixOperators() {
        expect("@dialect prelude;\ntype Num(Long v) {\n    def op Num (this !)      -> Num(fact(v));\n    def op Num (| this |)    -> Num(v < 0 ? -v : v);\n"
                + "    def op Long (this [ Int , Int ]) -> v * value + value2;\n    fun Long fact(Long n) -> n <= 1 ? 1 : n * fact(n - 1);\n    fun String toString() -> \"N\" + v;\n}\n"
                + "var Num a = Num(5);\nprintln(a!);\nvar Num b = Num(-7);\nprintln(|b|);\nprintln(a[3, 4]);\nprintln(a != Num(1) ? \"ne\" : \"eq\");",
                "N120\nN7\n19\nne\n");
    }

    @Test
    public void dialectV1RegexRangeNullAndWildcardCases() {
        expect("@dialect prelude;\nfun String kind(String s) {\n    return switch (s) { case null -> \"nil\"; case p\"[0-9]+\" -> \"digits\"; case p\"[a-z]+\" -> \"letters\"; case _ -> \"mixed\"; };\n}\n"
                + "println(kind(\"123\")); println(kind(\"abc\")); println(kind(\"a1\")); println(kind(null));\n"
                + "var Int n = 42;\nswitch (n) { case 0..<10 -> println(\"small\"); case 10..<100 -> println(\"medium\"); default -> println(\"large\"); }",
                "digits\nletters\nmixed\nnil\nmedium\n");
    }

    @Test
    public void dialectV1AliasDeclaredInAnotherFile() {
        expectSources("1\n",
                "@dialect prelude;\nimport java.util.*;\n@export type Names = List<String>;\n",
                "@dialect prelude;\nimport java.util.*;\nvar Names ns = ArrayList();\nns.add(\"x\");\nprintln(ns.size());\n");
    }

    @Test
    public void dialectV1NullSafetyRefusesNullForANonNullableType() {
        String head = "@dialect prelude;\n@nullsafety on;\n";
        expect(head + "var String? a = null;\nvar String b = \"x\";\nprintln(a ?? b);", "x\n");
        for (String bad : new String[]{"var String b = null;\nprintln(1);", "fun String f() -> null;\nprintln(1);", "var String b = \"x\";\nb = null;\nprintln(1);"}) {
            RunHelper.Result r = RunHelper.run(head + bad);
            Assertions.assertFalse(r.ok(), bad);
            Assertions.assertTrue(r.errors.contains("HL-E-NULL"), r.errors);
        }
        expect("@dialect prelude;\nvar String b = \"x\";\nb = null;\nprintln(1);", "1\n");// no directive: warn, not an error
        RunHelper.Result warn = RunHelper.run("@dialect prelude;\n@nullsafety warn;\nvar String b = null;\nprintln(1);");
        Assertions.assertTrue(warn.ok(), warn.toString());
        Assertions.assertTrue(warn.errors.contains("HL-W-NULL"), warn.errors);

        String module = "def module \"g:m#1\" {\n  props { hl.nullsafety = \"on\" }\n}\n";
        RunHelper.Result moduleBad = RunHelper.runSources(module, "@dialect prelude;\nvar String b = null;\nprintln(1);\n");
        Assertions.assertFalse(moduleBad.ok(), moduleBad.toString());
        Assertions.assertTrue(moduleBad.errors.contains("HL-E-NULL"), moduleBad.errors);
        expectSources("1\n", module, "@dialect prelude;\n@nullsafety off;\nvar String b = null;\nprintln(b == null ? 1 : 0);\n");
    }

    @Test
    public void dialectV1NullSafetyRefusesDereferenceBeforeATest() {
        String head = "@dialect prelude;\n@nullsafety on;\n";
        expect(head + "var String? a = \"xy\";\nif (a != null) { println(a.length()); }\nprintln(a?.length());", "2\n2\n");
        expect(head + "var String? t = null;\nif (t == null) { println(\"none\"); } else { println(t.length()); }", "none\n");
        expect(head + "fun Int f(String? s) { if (s == null) return 0; return s.length(); }\nprintln(f(\"abc\"));", "3\n");
        expect(head + "fun Int f(String? s) { if (null != s) return s.length(); return 0; }\nprintln(f(\"ab\"));", "2\n");
        RunHelper.Result r = RunHelper.run(head + "var String? a = \"xy\";\nprintln(a.length());");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NULL") && r.errors.contains("may be null"), r.errors);
        r = RunHelper.run(head + "var String? a = \"xy\";\nif (a != null) { println(a.length()); }\nprintln(a.length());");
        Assertions.assertFalse(r.ok(), "the test only guards its own branch: " + r);
        Assertions.assertTrue(r.errors.contains("HL-E-NULL"), r.errors);
    }

    @Test
    public void dialectV1OneJavaPackagePerFile() {
        expectSources("shop.model.Item 3\n",
                "@dialect prelude;\ndef package shop.app;\nimport shop.model.*;\nvar i = Item(3);\nprintln(i.getClass().getName() + \" \" + i.qty);\n",
                "@dialect prelude;\ndef package shop.model;\ntype Item(Int qty);\n");
    }

    @Test
    public void dialectV1PackagesWithModuleBlockAndCrossReferences() {
        expectSources("a.B:5\nz.Util\n",
                "def module \"org.example:demo#1.0\" { }\nimport a.*;\nimport z.*;\nvar b = B(5);\nprintln(b.show());\nprintln(Util().name());\n",
                "@dialect prelude;\ndef package a;\nimport z.*;\ntype B(Int n) { fun String show() -> getClass().getName() + \":\" + n; }\n",
                "@dialect prelude;\ndef package z;\ntype Util() { fun String name() -> getClass().getName(); }\n");
    }

    @Test
    public void dialectV1TopLevelFunctionsAreVisibleFromOtherFilesAndPackages() {
        expectSources("<q3>\n",
                "@dialect prelude;\nfun String tag(String s) -> \"<\" + s + \">\";\nprintln(Item(3).label());\n",
                "@dialect prelude;\ntype Item(Int qty) { fun String label() -> tag(\"q\" + qty); }\n");
        expectSources("<q3>\n",
                "@dialect prelude;\ndef package shop.app;\nimport shop.model.*;\nfun String tag(String s) -> \"<\" + s + \">\";\nprintln(Item(3).label());\n",
                "@dialect prelude;\ndef package shop.model;\ntype Item(Int qty) { fun String label() -> tag(\"q\" + qty); }\n");
    }

    @Test
    public void dialectV1TopLevelVariablesAreVisibleFromOtherFilesAndPackages() {
        expectSources("21\n",
                "@dialect prelude;\nvar Int rate = 7;\nprintln(Item(3).total());\n",
                "@dialect prelude;\ntype Item(Int qty) { fun Int total() -> qty * rate; }\n");
        expectSources("21\n",
                "@dialect prelude;\ndef package shop.app;\nimport shop.model.*;\nvar Int rate = 7;\nprintln(Item(3).total());\n",
                "@dialect prelude;\ndef package shop.model;\ntype Item(Int qty) { fun Int total() -> qty * rate; }\n");
    }

    @Test
    public void dialectV1ThreePackageProject() {
        expectSources("n=2 total=160 fee=16\nHL/BOOK/100\n",
                "@dialect prelude;\ndef package app;\nimport lib.model.*;\nimport lib.store.*;\nvar Int feePct = 10;\nfun Int fee(Int t) -> t * feePct / 100;\nvar s = Store();\ns.add(Book(\"HL\", 50));\ns.add(Book(\"Nuts\", 30));\nprintln(s.report());\nprintln(s.items.get(0).describe());\n",
                "@dialect prelude;\ndef package lib.model;\n@enum type Kind { BOOK, TOY }\n@interface type Priced { fun Int price(); }\n@abstract type Product(String name, Kind kind) : Priced {\n    fun String describe() -> name + \"/\" + kind + \"/\" + price();\n}\ntype Book(String name, Int pages) : Product(name, Kind.BOOK) {\n    fun Int price() -> pages * 2;\n}\n",
                "@dialect prelude;\ndef package lib.store;\nimport lib.model.*;\nimport java.util.*;\ntype Store() {\n    var List<Product> items = ArrayList();\n    fun void add(Product p) { items.add(p); }\n    fun Int total() { var Int t = 0; for (Product p : items) { t += p.price(); } return t; }\n    fun String report() -> \"n=\" + items.size() + \" total=\" + total() + \" fee=\" + fee(total());\n}\n");
    }

    @Test
    public void forEachWithADeclaredElementType() {
        expect("import java.util.*;\nList<String> items = ArrayList();\nitems.add(\"ab\");\nitems.add(\"cde\");\nint t = 0;\nfor (String p : items) { t += p.length(); }\nprintln(t);", "5\n");
    }

    @Test
    public void dialectV1ShopProjectWithGenericsLambdasAndPackages() {
        expectSources("o1 45.00 ok\no2 99.99 refused\nnot found: zz\n[ANA]\ntwo\n",
                "@dialect prelude;\ndef package shop.data;\nimport java.util.*;\ntype NotFound(String what) : RuntimeException(\"not found: \" + what);\ntype Repo<T>() {\n    var Map<String, T> byId = HashMap();\n    fun void put(String id, T v) { byId.put(id, v); }\n    fun T get(String id) {\n        var T v = byId.get(id);\n        if (v == null) throw NotFound(id);\n        return v;\n    }\n    fun List<T> all() -> ArrayList(byId.values());\n    fun Int size() -> byId.size();\n}\n",
                "@dialect prelude;\ndef package shop.domain;\nimport shop.data.*;\nimport java.util.*;\n@value type Money(Int cents) {\n    def op Money (this + Money) -> Money(cents + value.cents);\n    fun String toString() -> cents / 100 + \".\" + (cents % 100 < 10 ? \"0\" : \"\") + cents % 100;\n}\ntype Customer(String id, String name, Money credit);\ntype Order(String id, Customer who, List<Money> lines) {\n    fun Money total() { var Money t = Money(0); for (Money m : lines) { t = t + m; } return t; }\n    fun Boolean affordable() -> total().cents <= who.credit.cents;\n}\n",
                "@dialect prelude;\ndef package shop.app;\nimport shop.data.*;\nimport shop.domain.*;\nimport java.util.*;\nvar Repo<Customer> customers = Repo<Customer>();\ncustomers.put(\"c1\", Customer(\"c1\", \"Ana\", Money(5000)));\nvar orders = Repo<Order>();\norders.put(\"o1\", Order(\"o1\", customers.get(\"c1\"), List.of(Money(1999), Money(2501))));\norders.put(\"o2\", Order(\"o2\", customers.get(\"c1\"), List.of(Money(9999))));\nvar all = orders.all();\nall.sort((a, b) -> a.id.compareTo(b.id));\nfor (Order o : all) {\n    println(o.id + \" \" + o.total() + \" \" + (o.affordable() ? \"ok\" : \"refused\"));\n}\ntry { customers.get(\"zz\"); } catch (NotFound e) { println(e.getMessage()); }\nvar names = customers.all().map(c -> c.name.toUpperCase());\nprintln(names);\nswitch (orders.size()) { case 2 -> println(\"two\"); default -> println(\"other\"); }\n");
    }

    @Test
    public void listOfIsTypedFromItsElements() {
        expect("import java.util.*;\nfun int f(List<String> l) -> l.size();\nvar a = List.of(\"a\");\nvar b = List.of(\"a\",\"b\");\nvar c = List.of(1,2,3);\nString s = b.get(1);\nprintln(f(a) + f(b) + f(List.of(\"x\")) + \" \" + s + \" \" + (c.get(0) + 1));", "4 b 2\n");
    }

    @Test
    public void dialectV1ExplicitTypeArgumentsOnConstruction() {
        expect("@dialect prelude;\ntype Repo<T>() { var T v; fun void set(T x) { v = x; } fun T get() -> v; }\nvar r = Repo<String>();\nr.set(\"a\"); println(r.get());", "a\n");
    }

    @Test
    public void dialectV1ProjectWithEnumsInterfacesVarargsAndStreams() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.stream.*;\n\n@enum type Level(Int weight) { LOW(1), MID(5), HIGH(10) }\n\n@interface type Shape {\n    fun Double area();\n    fun String label() -> getClass().getSimpleName() + \"(\" + String.format(\"%.2f\", area()) + \")\";\n}\ntype Circle(Double r) : Shape { fun Double area() -> 3.14159 * r * r; }\ntype Rect(Double w, Double h) : Shape { fun Double area() -> w * h; }\n\ntype Counter() {\n    var Map<String, Int> counts = TreeMap();\n    fun void hit(String k) { counts.merge(k, 1, (a, b) -> a + b); }\n}\n\nfun Int sum(Int... xs) { var Int t = 0; for (Int x : xs) { t += x; } return t; }\n\nfun String grade(Int score) -> switch (score) {\n    case 90..100 -> \"A\";\n    case 70..89 -> \"B\";\n    default -> \"C\";\n};\n\nvar shapes = List.of(Circle(1.0), Rect(2.0, 3.0));\nfor (Shape s : shapes) { println(s.label()); }\nvar c = Counter();\nfor (String w : \"a b a c b a\".split(\" \")) { c.hit(w); }\nprintln(c.counts);\nprintln(sum(1, 2, 3) + \" \" + sum());\nprintln(grade(95) + grade(75) + grade(10));\nprintln(Level.HIGH.weight + Level.valueOf(\"MID\").weight);\nvar total = shapes.stream().mapToDouble(s -> s.area()).sum();\nprintln(String.format(\"%.1f\", total));\nvar evens = IntStream.rangeClosed(1, 10).filter(i -> i % 2 == 0).boxed().collect(Collectors.toList());\nprintln(evens);\nfor (e : c.counts.entrySet()) { println(e.getKey() + \"=\" + e.getValue()); }\nInt i = 0;\nwhile (i < 3) { i++; }\nprintln(i);\n",
                "Circle(3.14)\nRect(6.00)\n{a:3,b:2,c:1}\n6 0\nABC\n15\n9.1\n[2,4,6,8,10]\na=3\nb=2\nc=1\n3\n");
    }

    @Test
    public void userVarargsFunctionsAreCalledWithAnyNumberOfArguments() {
        expect("fun int count(int... xs) { return xs.length; }\nfun String join(String sep, String... p) { String r = \"\"; for (String x : p) { if (!r.isEmpty()) { r = r + sep; } r = r + x; } return r; }\nprintln(count() + \" \" + count(1) + \" \" + count(1,2,3) + \" \" + join(\"-\", \"a\", \"b\"));", "0 1 3 a-b\n");
    }

    @Test
    public void anArrayCanBePassedToAVariableArityParameter() {
        expect("fun int f(CharSequence... a) -> a.length;\nvar s = \"a b c\".split(\" \");\nprintln(String.join(\"-\", s) + \" \" + f(s) + f(\"x\") + f());", "a-b-c 310\n");
    }

    @Test
    public void dialectV1InheritanceSuperCallsOptionalAndTryFinally() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\n\n@abstract type Account(String id, Int balance) {\n    fun void deposit(Int n) { require(n > 0, \"positive only\"); balance += n; }\n    fun void withdraw(Int n) { if (n > balance) throw IllegalStateException(\"insufficient: \" + id); balance -= n; }\n    fun String kind() -> \"plain\";\n    fun String toString() -> kind() + \":\" + id + \"=\" + balance;\n}\ntype Savings(String id, Int balance, Int rate) : Account(id, balance) {\n    fun String kind() -> \"savings\";\n    fun void deposit(Int n) { super.deposit(n); balance += n * rate / 100; }\n}\ntype Checking(String id, Int balance) : Account(id, balance);\n\ntype Bank() {\n    var Map<String, Account> accounts = LinkedHashMap();\n    static var Int opened = 0;\n    fun Account open(Account a) { accounts.put(a.id, a); opened++; return a; }\n    fun Optional<Account> find(String id) -> Optional.ofNullable(accounts.get(id));\n    fun Int total() { var Int t = 0; for (Account a : accounts.values()) { t += a.balance; } return t; }\n}\n\nvar bank = Bank();\nbank.open(Savings(\"s1\", 1000, 5));\nbank.open(Checking(\"c1\", 200));\nbank.find(\"s1\").ifPresent(a -> a.deposit(100));\nprintln(bank.find(\"s1\").map(a -> a.toString()).orElse(\"none\"));\nprintln(bank.find(\"zz\").map(a -> a.toString()).orElse(\"none\"));\ntry {\n    bank.find(\"c1\").get().withdraw(500);\n} catch (IllegalStateException e) {\n    println(\"caught \" + e.getMessage());\n} finally {\n    println(\"done\");\n}\nvar sorted = new ArrayList<Account>(bank.accounts.values());\nsorted.sort(Comparator.comparing(a -> a.balance));\nfor (Account a : sorted) { println(a); }\nprintln(bank.total() + \" \" + Bank.opened);\nRunnable r = () -> println(\"anon\");\nr.run();\nFunction<Int, Int> twice = x -> x * 2;\nSupplier<String> sup = () -> \"sup\";\nprintln(twice.apply(21) + sup.get());\nvar sb = StringBuilder();\nfor (i : 1..3) { sb.append(i).append(','); }\nprintln(sb);\nString cmd = \"stop\";\nswitch (cmd) { case \"go\" -> println(\"going\"); case \"stop\" -> println(\"stopping\"); default -> println(\"?\"); }\n",
                "savings:s1=1105\nnone\ncaught insufficient: c1\ndone\nplain:c1=200\nsavings:s1=1105\n1305 2\nanon\n42sup\n1,2,3,\nstopping\n");
    }

    @Test
    public void dialectV1NewIsAnAliasOfCallStyleConstruction() {
        expect("@dialect prelude;\nimport java.util.*;\nvar l = new ArrayList<String>();\nl.add(\"ab\");\nvar m = new HashMap<String,Integer>();\nm.put(\"k\", 2);\nprintln(l.get(0).length() + \" \" + m + \" \" + new StringBuilder(\"xy\").reverse());", "2 {k=2} yx\n");
    }


    @Test
    public void dialectV1ParamMarkerMakesAConstructorOnlyParameter() {
        // `w` is constructor-only (not a field) but a field initializer can read it; `h` is a field
        expect("@dialect prelude;\ntype Window(@param Int w, Int h) { var Int area = w * h; }\nvar x = Window(3, 4);\nprintln(x.h + \" \" + x.area);", "4 12\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\ntype Window(@param Int w) { }\nprintln(Window(3).w);");
        Assertions.assertFalse(r.ok(), "a constructor-only parameter is not a member: " + r);
    }

    @Test
    public void dialectV1ParamMarkerParameterInAFunctionBodyIsAnHlError() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\ntype Window(@param Int w, Int h) { fun Int twice() { return w * 2; } }\nprintln(Window(3, 4).twice());");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-PARAM-MEMBER"), r.errors);
        // a function parameter of the same name shadows it: no error
        expect("@dialect prelude;\ntype Window(@param Int w, Int h) { fun Int scale(Int w) { return w * h; } }\nprintln(Window(3, 4).scale(5));", "20\n");
    }

    @Test
    public void dialectV1FifthProjectGenericSupertypeArraysBitOpsAndMapConstruction() {
        expect("@dialect prelude;\nimport java.util.*;\n\ntype ParseError(String msg) : RuntimeException(msg);\n\ntype Point(Int x, Int y) : Comparable<Point> {\n    fun Int compareTo(Point o) -> x != o.x ? Integer.compare(x, o.x) : Integer.compare(y, o.y);\n    fun String toString() -> \"(\" + x + \",\" + y + \")\";\n    fun Boolean equals(Object o) -> o is Point && ((Point) o).x == x && ((Point) o).y == y;\n    fun Int hashCode() -> x * 31 + y;\n}\n\ntype Grid(Int w, Int h) {\n    var Int[h][w] cells;\n    fun void set(Int x, Int y, Int v) { cells[y][x] = v; }\n    fun Int sum() {\n        var Int t = 0;\n        for (Int[] row : cells) { for (Int c : row) { t += c; } }\n        return t;\n    }\n}\n\nfun Int fib(Int n) -> n < 2 ? n : fib(n - 1) + fib(n - 2);\n\nfun Int parse(String s) {\n    try { return Integer.parseInt(s.trim()); }\n    catch (NumberFormatException e) { throw ParseError(\"bad number: \" + s); }\n}\n\nvar pts = TreeSet<Point>();\npts.add(Point(2, 1)); pts.add(Point(1, 5)); pts.add(Point(1, 2)); pts.add(Point(1, 2));\nprintln(pts);\nvar g = Grid(3, 2);\ng.set(1, 1, 7); g.set(2, 0, 5);\nprintln(g.sum());\nprintln(fib(15));\ntry { parse(\" 12 \"); println(parse(\" 12 \")); parse(\"x\"); }\ncatch (ParseError e) { println(e.getMessage()); }\nvar words = \"the quick brown fox jumps over the lazy dog the end\".split(\" \");\nvar freq = HashMap<String, Int>();\nfor (String w : words) { freq.put(w, freq.getOrDefault(w, 0) + 1); }\nvar keys = ArrayList<String>(freq.keySet());\nCollections.sort(keys);\nfor (String k : keys) { if (freq.get(k) > 1) println(k + \":\" + freq.get(k)); }\nprintln((5 & 3) + \" \" + (5 | 3) + \" \" + (1 << 4));\nvar sb = StringBuilder();\nfor (i : 0..<5) { sb.append(i * i); if (i < 4) sb.append(\"|\"); }\nprintln(sb.toString().toUpperCase());\nLong big = 1L << 40;\nprintln(big + \" \" + Math.max(3, 9) + \" \" + Math.abs(-2.5));\nprintln(Point(1, 2).equals(Point(1, 2)) + \" \" + (Point(1,2).hashCode() == Point(1,2).hashCode()));\n", "[(1,2),(1,5),(2,1)]\n12\n610\n12\nbad number: x\nthe:3\n1 7 16\n0|1|4|9|16\n1099511627776 9 2.5\ntrue true\n");
    }

    @Test
    public void dialectV1SixthProjectVisitorsDoWhileLabelsAndCasts() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\nimport java.util.stream.*;\n\n@interface type Visitor<R> { fun R num(Int v); fun R add(Node l, Node r); fun R mul(Node l, Node r); }\n@abstract type Node {\n    fun abstract <R> R accept(Visitor<R> v);\n}\ntype Num(Int v) : Node { fun <R> R accept(Visitor<R> vis) -> vis.num(v); }\ntype Add(Node l, Node r) : Node { fun <R> R accept(Visitor<R> vis) -> vis.add(l, r); }\ntype Mul(Node l, Node r) : Node { fun <R> R accept(Visitor<R> vis) -> vis.mul(l, r); }\n\ntype Eval() : Visitor<Int> {\n    fun Int num(Int v) -> v;\n    fun Int add(Node l, Node r) -> l.accept(this) + r.accept(this);\n    fun Int mul(Node l, Node r) -> l.accept(this) * r.accept(this);\n}\ntype Show() : Visitor<String> {\n    fun String num(Int v) -> \"\" + v;\n    fun String add(Node l, Node r) -> \"(\" + l.accept(this) + \" + \" + r.accept(this) + \")\";\n    fun String mul(Node l, Node r) -> l.accept(this) + \" * \" + r.accept(this);\n}\n\ntype Stack<T>() {\n    var List<T> items = ArrayList();\n    fun void push(T x) { items.add(x); }\n    fun T pop() { return items.remove(items.size() - 1); }\n    fun Boolean isEmpty() -> items.isEmpty();\n}\n\nfun Int rpn(String expr) {\n    var st = Stack<Int>();\n    for (String tok : expr.split(\" \")) {\n        switch (tok) {\n            case \"+\" -> { var b = st.pop(); var a = st.pop(); st.push(a + b); }\n            case \"*\" -> { var b = st.pop(); var a = st.pop(); st.push(a * b); }\n            default -> st.push(Integer.parseInt(tok));\n        }\n    }\n    return st.pop();\n}\n\nvar tree = Add(Num(2), Mul(Num(3), Num(4)));\nprintln(tree.accept(Show()) + \" = \" + tree.accept(Eval()));\nprintln(rpn(\"3 4 + 5 *\"));\n\nvar names = List.of(\"ann\", \"bob\", \"cy\", \"dave\", \"eve\", \"fay\");\nvar byLen = names.stream().collect(Collectors.groupingBy(s -> s.length()));\nprintln(byLen);\nprintln(names.stream().filter(s -> s.length() == 3).map(s -> s.toUpperCase()).collect(Collectors.joining(\",\")));\nInt n = 0;\ndo { n += 2; } while (n < 7);\nprintln(n);\nouter: for (i : 1..3) { for (j : 1..3) { if (i * j == 4) break outer; print(i * j + \" \"); } }\nprintln();\nChar c = 'a';\nc++;\nprintln(c + \" \" + (Int) c + \" \" + Character.toUpperCase(c));\nBiFunction<Int, Int, Int> gcd = (a, b) -> { var x = a; var y = b; while (y != 0) { var t = y; y = x % y; x = t; } return x; };\nprintln(gcd.apply(48, 18));\nvar opt = Optional.of(\"hi\").map(s -> s + \"!\").filter(s -> s.length() > 2);\nprintln(opt.orElse(\"none\"));\n", "(2 + 3 * 4) = 14\n35\n{2:[cy],3:[ann,bob,eve,fay],4:[dave]}\nANN,BOB,EVE,FAY\n8\n1 2 3 2 \nb 98 B\n6\nhi!\n");
        // `break 1` leaves two loops (the numeric form of a label), `continue 1` continues the outer one
        expect("println(\"x\");\nfor (int i=1;i<4;i++) { for (int j=1;j<4;j++) { if (j==2) continue 1; if (i==3) break 1; print(i*10+j + \" \"); } }\nprintln();", "x\n11 21 \n");
    }

    @Test
    public void dialectV1NullSafetyGuardsTernaryBranches() {
        String head = "@dialect prelude;\n@nullsafety on;\n";
        expect(head + "fun Int f(String? s) { return s != null ? s.length() : 0; }\nprintln(f(\"abc\"));", "3\n");
        expect(head + "fun Int f(String? s) { return s == null ? 0 : s.length(); }\nprintln(f(\"abcd\"));", "4\n");
        expect(head + "fun Int f(String? s) { return (null != s) ? s.length() : 0; }\nprintln(f(\"ab\"));", "2\n");
        RunHelper.Result r = RunHelper.run(head + "fun Int f(String? s) { var Int n = s != null ? s.length() : 0; return s.length(); }\n");
        Assertions.assertFalse(r.ok(), "the ternary guards only its true branch: " + r);
        Assertions.assertTrue(r.errors.contains("HL-E-NULL"), r.errors);
    }

    @Test
    public void doWhileConditionCanOmitParentheses() {
        expect("@dialect prelude;\nvar Int n = 0;\ndo { n += 2; } while n < 7;\nprintln(n);\n"
                + "var Int m = 0;\ndo m++; while m < 3;\nprintln(m);",
                "8\n3\n");
    }

    @Test
    public void valueTypesMayOnlyExtendValueTypesOrInterfaces() {
        expect("@dialect prelude;\n@interface type Named { fun String name(); }\n"
                + "@value type P(Int x) : Named { fun String name() -> \"P\"; }\nprintln(P(1).name());", "P\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\ntype Identity(Int x);\n@value type Bad(Int x) : Identity(x);\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-VALUE"), r.errors);
        r = RunHelper.run("@dialect prelude;\n@value type Base(Int x);\ntype Bad(Int x) : Base(x);\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-VALUE"), r.errors);
    }

    @Test
    public void valueTypesRejectIdentityOperations() {
        expect("@dialect prelude;\n@value type Point(Int x, Int y);\nprintln(Point(1, 2).x);", "1\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\n@value type Point(Int x, Int y);\n"
                + "var Point p = Point(1, 2);\nprintln(System.identityHashCode(p));\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NO-IDENTITY"), r.errors);
        r = RunHelper.run("@dialect prelude;\n@value type Point(Int x, Int y);\n"
                + "var Point p = Point(1, 2);\np.notify();\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NO-IDENTITY"), r.errors);
        r = RunHelper.run("@dialect prelude;\n@value type Point(Int x, Int y);\n"
                + "fun <T extends Point> Int id(T p) -> System.identityHashCode(p);\nprintln(id(Point(1, 2)));\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NO-IDENTITY"), r.errors);
        r = RunHelper.run("@dialect prelude;\nimport java.lang.ref.*;\n@value type Point(Int x, Int y);\n"
                + "var WeakReference<Point> w = WeakReference(Point(1, 2));\nprintln(w.get());\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NO-IDENTITY"), r.errors);
    }

    @Test
    public void modifierCombinationsAreValidated() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\ntype T() { @private @public var Int x = 1; }\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-MODIFIER"), r.errors);
        r = RunHelper.run("@dialect prelude;\ntype T() { @abstract @final fun Int f(); }\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-MODIFIER"), r.errors);
        r = RunHelper.run("@dialect prelude;\n@abstract type T() { @static @abstract fun Int f(); }\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-MODIFIER"), r.errors);
        expect("@dialect prelude;\n@abstract type T() { @abstract fun Int f(); }\ntype C() : T() { fun Int f() -> 2; }\nprintln(C().f());", "2\n");
    }

    @Test
    public void modifierPlacementIsValidated() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\nfun void f() { @public var Int x = 1; }\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-MODIFIER"), r.errors);
        r = RunHelper.run("@dialect prelude;\ntype T() { @abstract var Int x = 1; }\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-MODIFIER"), r.errors);
        expect("@dialect prelude;\ntype T() { @private var Int x = 1; fun Int get() -> x; }\nprintln(T().get());", "1\n");
    }

    @Test
    public void dialectV1NullSafetyGuardsThisFieldAccesses() {
        String head = "@dialect prelude;\n@nullsafety on;\n";
        expect(head + "type Box(String? value) { fun Int len() { if (this.value != null) { return this.value.length(); } return 0; } }\n"
                + "println(Box(\"abc\").len());\nprintln(Box(null).len());", "3\n0\n");
        RunHelper.Result r = RunHelper.run(head + "type Box(String? value) { fun Int len() -> this.value.length(); }\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NULL"), r.errors);
        r = RunHelper.run(head + "type Box(String? value) { fun Int len() { if (this.value != null) { this.value = null; return this.value.length(); } return 0; } }\n");
        Assertions.assertFalse(r.ok(), "assignment invalidates the this-field guard: " + r);
        Assertions.assertTrue(r.errors.contains("HL-E-NULL"), r.errors);
    }

    @Test
    public void dialectV1NullSafetyGuardsWhileLoopBodies() {
        String head = "@dialect prelude;\n@nullsafety on;\n";
        expect(head + "fun Int f(String? s) { var Int n = 0; while (s != null) { n += s.length(); s = null; } return n; }\nprintln(f(\"abc\"));",
                "3\n");
        expect(head + "fun Int f(String? s) { var Int n = 0; while (null != s) { n += s.length(); s = null; } return n; }\nprintln(f(\"ab\"));",
                "2\n");
        RunHelper.Result r = RunHelper.run(head + "fun Int f(String? s) { var Int n = 0; while (s != null) { s = null; n += s.length(); } return n; }\n");
        Assertions.assertFalse(r.ok(), "an assignment invalidates the loop guard: " + r);
        Assertions.assertTrue(r.errors.contains("HL-E-NULL"), r.errors);
        r = RunHelper.run(head + "fun Int f(String? s) { var Int n = 0; while (s != null) { n += s.length(); break; } return s.length(); }\n");
        Assertions.assertFalse(r.ok(), "the loop guard does not leak after the loop: " + r);
        Assertions.assertTrue(r.errors.contains("HL-E-NULL"), r.errors);
    }

    @Test
    public void dialectV1SeventhProjectEnumsIterablesMatricesExceptionsAndPatterns() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\n\n@enum type Op(String sym) {\n    ADD(\"+\"), SUB(\"-\"), MUL(\"*\");\n    fun Int apply(Int a, Int b) {\n        return switch (this) { case ADD -> a + b; case SUB -> a - b; case MUL -> a * b; };\n    }\n}\n\ntype Countdown(Int from) : Iterable<Integer> {\n    fun Iterator<Integer> iterator() -> IntStreamHelper.down(from).iterator();\n}\ntype IntStreamHelper() {\n    static fun List<Integer> down(Int n) {\n        var l = ArrayList<Integer>();\n        for (Int i = n; i > 0; i--) { l.add(i); }\n        return l;\n    }\n}\n\ntype Matrix(Int n) {\n    var Int[n][n] data;\n    fun Matrix times(Matrix o) {\n        var r = Matrix(n);\n        for (i : 0..<n) { for (j : 0..<n) { var Int s = 0; for (k : 0..<n) { s += data[i][k] * o.data[k][j]; } r.data[i][j] = s; } }\n        return r;\n    }\n    fun String toString() {\n        var sb = StringBuilder();\n        for (Int[] row : data) { sb.append(Arrays.toString(row)).append(\";\"); }\n        return sb.toString();\n    }\n}\n\ntype InsufficientFunds(Int missing) : Exception(\"short by \" + missing);\n\nfun void pay(Int have, Int cost) throws InsufficientFunds {\n    if (have < cost) throw InsufficientFunds(cost - have);\n}\n\nfun <T extends Comparable<T>> T maxOf(List<T> xs) {\n    var best = xs.get(0);\n    for (T x : xs) { if (x.compareTo(best) > 0) best = x; }\n    return best;\n}\n\nfun String describe(Object o) -> switch (o) {\n    case is Integer i if i > 10 -> \"big \" + i;\n    case is Integer i -> \"int \" + i;\n    case is String s -> \"str \" + s.length();\n    default -> \"other\";\n};\n\nfor (op : Op.values()) { println(op + op.sym + op.apply(6, 3)); }\nvar total = 0;\nfor (Int x : Countdown(4)) { total += x; }\nprintln(total);\nvar m = Matrix(2);\nm.data[0][0] = 1; m.data[0][1] = 2; m.data[1][0] = 3; m.data[1][1] = 4;\nprintln(m.times(m));\ntry { pay(5, 8); } catch (InsufficientFunds e) { println(e.getMessage() + \" \" + e.missing); }\nprintln(maxOf(List.of(3, 9, 4)) + \" \" + maxOf(List.of(\"pear\", \"apple\")));\nprintln(describe(42) + \",\" + describe(7) + \",\" + describe(\"hey\") + \",\" + describe(2.5));\nvar counts = TreeMap<Character, Int>();\nfor (Char ch : \"hello world\".toCharArray()) { if (ch != ' ') counts.merge(ch, 1, (a, b) -> a + b); }\nprintln(counts);\nSupplier<List<String>> mk = () -> new ArrayList<String>();\nvar l2 = mk.get(); l2.add(\"z\"); l2.add(\"a\"); Collections.sort(l2);\nprintln(l2 + \" \" + String.join(\"/\", l2));\nLong big = 1L; for (i : 1..20) { big *= i; }\nprintln(big + \" \" + Long.MAX_VALUE / big);\nprintln(String.format(\"%5.1f|%-4d|%s\", 3.14159, 42, true));\nprintln(Math.floorMod(-7, 3) + \" \" + (-7 % 3) + \" \" + Math.sqrt(144.0) + \" \" + (7 / 2) + \" \" + (7 / 2.0));\n", "ADD+9\nSUB-3\nMUL*18\n10\n[7, 10];[15, 22];\nshort by 3 3\n9 pear\nbig 42,int 7,str 3,other\n{d:1,e:1,h:1,l:3,o:2,r:1,w:1}\n[a, z] a/z\n2432902008176640000 3\n  3.1|42  |true\n2 -1 12.0 3 3.5\n");
    }

    @Test
    public void aMemberOfAnExpressionCanBeIndexed() {
        expect("var s = \"abc\";\nprintln(s.toCharArray()[1] + \" \" + s.getBytes()[0]);\nclass M { int[] a = [5,6]; int[][] b = [[1,2],[3,4]]; }\nM m = M();\nm.a[1] = 9;\nm.b[1][0] += 10;\nprintln(m.a[1] + \" \" + m.b[1][0]);", "b 97\n9 13\n");
    }

    @Test
    public void dialectV1EighthProjectEventsCachesTextBlocksAndLambdaStatements() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\nimport java.util.stream.*;\n\n@interface type Event { fun String name(); }\ntype Click(Int x, Int y) : Event { fun String name() -> \"click\"; }\ntype Key(Char c) : Event { fun String name() -> \"key\"; }\n\ntype Bus() {\n    var Map<String, List<Consumer<Event>>> handlers = HashMap();\n    fun void on(String n, Consumer<Event> h) {\n        handlers.computeIfAbsent(n, k -> new ArrayList<Consumer<Event>>()).add(h);\n    }\n    fun Int emit(Event e) {\n        var hs = handlers.getOrDefault(e.name(), List.of());\n        for (h : hs) { h.accept(e); }\n        return hs.size();\n    }\n}\n\ntype Account(String id, Int cents) {\n    static var Int created = 0;\n    var List<String> log = ArrayList();\n    fun void touch() { created++; }\n    fun Account deposit(Int c) { cents += c; log.add(\"dep \" + c); return this; }\n    fun Account withdraw(Int c) {\n        if (c > cents) { throw IllegalArgumentException(\"no funds\"); }\n        cents -= c; log.add(\"wd \" + c); return this;\n    }\n}\n\ntype Cache<K, V>(Int cap) {\n    var LinkedHashMap<K, V> m = LinkedHashMap();\n    fun V get(K k) -> m.get(k);\n    fun void put(K k, V v) {\n        if (m.size() >= cap && !m.containsKey(k)) {\n            var first = m.keySet().iterator().next();\n            m.remove(first);\n        }\n        m.put(k, v);\n    }\n    fun String keys() -> m.keySet().toString();\n}\n\nfun String fizz(Int n) -> n % 15 == 0 ? \"FizzBuzz\" : n % 5 == 0 ? \"Buzz\" : n % 3 == 0 ? \"Fizz\" : \"\" + n;\n\nfun Boolean isPrime(Int n) {\n    if (n < 2) return false;\n    for (i : 2..n) { if (i * i > n) break; if (n % i == 0) return false; }\n    return true;\n}\n\nvar bus = Bus();\nvar seen = ArrayList<String>();\nbus.on(\"click\", e -> seen.add(\"c:\" + ((Click) e).x));\nbus.on(\"click\", e -> seen.add(\"c2\"));\nbus.on(\"key\", e -> seen.add(\"k:\" + ((Key) e).c));\nprintln(bus.emit(Click(3, 4)) + \" \" + bus.emit(Key('q')) + \" \" + bus.emit(Click(0, 0)));\nprintln(seen);\nvar a = Account(\"a\", 100);\na.deposit(50).withdraw(30);\nprintln(a.cents + \" \" + a.log);\ntry { a.withdraw(1000); } catch (IllegalArgumentException e) { println(\"err \" + e.getMessage()); }\nvar cache = Cache<String, Int>(2);\ncache.put(\"a\", 1); cache.put(\"b\", 2); cache.put(\"c\", 3);\nprintln(cache.keys() + \" \" + cache.get(\"c\"));\nprintln(IntStream.rangeClosed(1, 15).mapToObj(i -> fizz(i)).collect(Collectors.joining(\" \")));\nprintln(IntStream.rangeClosed(1, 30).filter(i -> isPrime(i)).boxed().collect(Collectors.toList()));\nvar words = Arrays.asList(\"delta\", \"alpha\", \"charlie\", \"bravo\");\nwords.sort(Comparator.comparing((String w) -> w.length()).thenComparing(Comparator.naturalOrder()));\nprintln(words);\nvar nested = List.of(List.of(1, 2), List.of(3), List.of());\nprintln(nested.stream().flatMap(l -> l.stream()).mapToInt(i -> i).sum());\nvar text = \"\"\"\n    hello\n      world\n    \"\"\";\nprintln(text.length() + \" \" + text.strip().lines().count());\nObject o = a;\nif (o is Account) { println(\"acct \" + ((Account) o).id); }\nString s = null;\nprintln(s ?? \"default\");\nprintln(Account.created);\n", "2 1 2\n[c:3,c2,k:q,c:0,c2]\n120 [dep 50, wd 30]\nerr no funds\n[b, c] 3\n1 2 Fizz 4 Buzz Fizz 7 8 Fizz Buzz 11 Fizz 13 14 FizzBuzz\n[2,3,5,7,11,13,17,19,23,29]\n[alpha,bravo,delta,charlie]\n6\n14 2\nacct a\ndefault\n0\n");
    }

    @Test
    public void groupingByKeepsTheTypeOfItsKeyLambda() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.stream.*;\nvar names = List.of(\"ann\", \"bob\", \"cy\", \"dave\");\nvar byLen = names.stream().collect(Collectors.groupingBy(s -> s.length()));\nInt n = byLen.get(3).size();\nMap<Int, List<String>> typed = byLen;\nprintln(n + \" \" + typed.get(2));\nvar counts = names.stream().collect(Collectors.groupingBy(s -> s.charAt(0), Collectors.counting()));\nprintln(counts.size());", "2 [cy]\n4\n");
    }

    @Test
    public void dialectV1CaretIsXorAndDoubleCaretIsPower() {
        expect("@dialect prelude;\nprintln((5 ^ 3) + \" \" + (2 ^^ 10) + \" \" + (2.0 ^^ 0.5) + \" \" + (1 + 2 ^^ 3 * 2) + \" \" + (6 ^ 3 & 5) + \" \" + (2 ^^ 3 ^^ 2));\nInt x = 12; x ^= 5; println(x);\nprintln(true ^ false);", "6 1024 1.4142135623730951 17 7 512\n9\ntrue\n");
    }

    @Test
    public void dialectV1ForAndIfOutsideTemplatesAreEvaluatedWithoutParameters() {
        expect("@dialect prelude;\ntype Point(Int x, Int y);\ntype Util() {\n    \\for (n : [1, 2, 3]) { static fun Int times\\{n}(Int v) -> v * \\{n}; }\n}\nfun String shape() {\n    var s = \"\";\n    \\for (f : Point.fields) { s += \"\\{f.name}:\\{f.type.base.name} \"; }\n    \\if (1 == 1) { s += \"yes\"; } \\else { s += \"no\"; }\n    return s;\n}\nprintln(Util.times3(5) + \" \" + Util.times2(5));\nprintln(shape());\nprintln(\"interp \\{1 + 1}\");\n", "15 10\nx:int y:int yes\ninterp {1 + 1}\n");
    }

    @Test
    public void dialectV1AnonymousClassesCaptureLocalsAndTheEnclosingObject() {
        expect("@dialect prelude;\nimport java.util.*;\n\n@abstract type Shape(String name) {\n    fun abstract Double area();\n    fun String describe() -> name + \":\" + area();\n}\n\ntype Counter() {\n    var Int total = 0;\n    fun Runnable adder(Int step) {\n        return new Runnable() { fun void run() { total += step; } };\n    }\n    fun Comparator<String> byLen() {\n        return new Comparator<String>() {\n            fun Int compare(String a, String b) -> a.length() - b.length();\n        };\n    }\n}\n\nfun Shape square(Double side) {\n    return new Shape(\"sq\") { fun Double area() -> side * side; };\n}\n\nvar c = Counter();\nvar r = c.adder(5);\nr.run(); r.run();\nprintln(c.total);\nvar words = ArrayList<String>(List.of(\"ccc\", \"a\", \"bb\"));\nCollections.sort(words, c.byLen());\nprintln(words);\nprintln(square(3.0).describe());\n", "10\n[a,bb,ccc]\nsq:9.0\n");
    }

    @Test
    public void aCapturedLocalThatIsAssignedLivesInACell() {
        expect("@dialect prelude;\nimport java.util.*;\nfun Runnable counter() {\n    var Int n = 0;\n    return new Runnable() { fun void run() { n++; println(\"n=\" + n); } };\n}\nfun Int sumUp(List<Int> xs) {\n    var Int total = 0;\n    xs.forEach(x -> total += x);\n    return total;\n}\nvar r = counter();\nr.run(); r.run();\nprintln(sumUp(List.of(1, 2, 3)));\n", "n=1\nn=2\n6\n");
    }

    @Test
    public void dialectV1AnonymousClassesInFieldsArgumentsAndNested() {
        expect("@dialect prelude;\nimport java.util.*;\ntype Widget(String label) {\n    var Runnable click = new Runnable() { fun void run() { println(\"click \" + label); } };\n    var String last = \"\";\n    fun void each(List<String> xs) {\n        xs.forEach(new java.util.function.Consumer<String>() {\n            fun void accept(String s) { last = s; }\n        });\n    }\n}\nvar w = Widget(\"ok\");\nw.click.run();\nw.each(List.of(\"a\", \"b\"));\nprintln(w.last);\nvar outer = new Runnable() { fun void run() {\n    var inner = new Runnable() { fun void run() { println(\"inner\"); } };\n    inner.run();\n} };\nouter.run();\nprintln(new Object() { fun String toString() -> \"anon-str\"; }.toString());\n", "click ok\nb\ninner\nanon-str\n");
    }

    @Test
    public void dialectV1UserInfixOperatorsAndPrecedenceGroups() {
        expect("@dialect prelude;\ndef precedence pipe { above add; assoc left; }\ndef precedence weak { below add; assoc right; }\ntype Money(Int c) {\n    def op Money (this <+> Money other) in pipe { return Money(c * 100 + other.c); }\n    def op Money (this +++ Money other) in weak { return Money(c * 10 + other.c); }\n    def op Money (this <|> Money other) { return Money(c - other.c); }\n}\nprintln((Money(1) <+> Money(2)).c);\nprintln((Money(9) <|> Money(2)).c);\nprintln((Money(1) +++ Money(2) +++ Money(3)).c);\nprintln((Money(5) <|> Money(2) <|> Money(1)).c);\nprintln((Money(1) <+> Money(2) +++ Money(3)).c);\n", "102\n7\n33\n2\n1023\n");
    }

    @Test
    public void dialectV1SyntaxFormsMakeALinqLikeQuery() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.stream.*;\n\ndef syntax query {\n    from \\x:id in \\src [where \\cond] [orderby \\key] select \\out\n} => {\n    \\src.stream()\\?cond{.filter(\\x -> \\cond)}\\?key{.sorted(Comparator.comparing(\\x -> \\key))}.map(\\x -> \\out).collect(Collectors.toList())\n};\n\ntype Person(String name, Int age);\nvar people = List.of(Person(\"ann\", 31), Person(\"bob\", 17), Person(\"cy\", 45), Person(\"dee\", 22));\nvar adults = from p in people where p.age >= 18 orderby p.age select p.name;\nprintln(adults);\nvar all = from p in people select p.age + 1;\nprintln(all);\n", "[dee,ann,cy]\n[32,18,46,23]\n");
    }

    @Test
    public void dialectV1SyntaxPackFromALocalFolder() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("hlpack");
        java.nio.file.Files.write(dir.resolve("twice.hl"), "def syntax twice { twice \\x } => { ((\\x) * 2) };".getBytes());
        expect("@dialect prelude;\ndef syntax path \"" + dir.toString().replace("\\", "/") + "\";\nprintln(twice 21);\nprintln(twice (3 + 4));", "42\n14\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\ndef syntax \"no-such-pack\";\nprintln(1);");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-SYNTAX-PACK"), r.errors);
    }

    @Test
    public void dialectV1SyntaxPackFromTheClassPath() {
        expect("@dialect prelude;\ndef syntax \"query\";\nimport java.util.*;\ntype P(String name, Int age);\nvar l = List.of(P(\"a\", 3), P(\"b\", 1));\nprintln(from p in l orderby p.age select p.name);", "[b,a]\n");
    }

    @Test
    public void dialectV1SyntaxFormsRepeatAClause() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.stream.*;\n"
                + "def syntax query { from \\x:id in \\src {where \\cond}* select \\out } => { \\src.stream()\\*{.filter(\\x -> \\cond)}.map(\\x -> \\out).collect(Collectors.toList()) };\n"
                + "var l = List.of(5, 12, 25, 31, 47);\n"
                + "println(from n in l where n > 10 where n < 40 where n % 2 == 1 select n * 2);\n"
                + "println(from n in l select n);", "[50,62]\n[5,12,25,31,47]\n");
    }

    @Test
    public void dialectV1NinthProjectOperatorsFormsAnonymousClassesAndTextBlocks() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\nimport java.util.stream.*;\n\ndef precedence tight { above mul; assoc left; }\n\ntype Vec(Double x, Double y) {\n    def op Vec (this + Vec o) { return Vec(x + o.x, y + o.y); }\n    def op Vec (this * Double k) { return Vec(x * k, y * k); }\n    def op Double (this <*> Vec o) in tight { return x * o.x + y * o.y; }\n    fun String toString() -> \"(\" + x + \", \" + y + \")\";\n}\n\ndef syntax unless { unless \\c do \\body } => { if (!(\\c)) { \\body; } };\n\n@interface type Handler<T> { fun Boolean handle(T event); }\n\ntype Dispatcher<T>() {\n    var List<Handler<T>> handlers = ArrayList();\n    var Int handled = 0;\n    fun Dispatcher<T> on(Handler<T> h) { handlers.add(h); return this; }\n    fun void fire(T ev) {\n        for (h : handlers) { if (h.handle(ev)) { handled++; } }\n    }\n}\n\nfun <T> List<List<T>> chunks(List<T> xs, Int size) {\n    var out = ArrayList<List<T>>();\n    var Int i = 0;\n    while (i < xs.size()) {\n        out.add(xs.subList(i, Math.min(i + size, xs.size())));\n        i += size;\n    }\n    return out;\n}\n\nvar v = Vec(1.0, 2.0) + Vec(3.0, 4.0) * 2.0;\nprintln(v);\nprintln(Vec(1.0, 2.0) <*> Vec(3.0, 4.0));\n\nvar d = Dispatcher<String>();\nvar Int longOnes = 0;\nd.on(new Handler<String>() { fun Boolean handle(String e) { if (e.length() > 3) { longOnes++; return true; } return false; } })\n .on(e -> e.startsWith(\"a\"));\nfor (w in List.of(\"alpha\", \"be\", \"gamma\", \"ab\")) { d.fire(w); }\nprintln(d.handled + \" \" + longOnes);\n\nvar i = 0;\nunless i > 0 do println(\"zero\");\ndo { i += 3; } while (i < 10);\nprintln(i);\n\nprintln(chunks(List.of(1, 2, 3, 4, 5), 2));\nvar stats = IntStream.rangeClosed(1, 10).boxed().collect(Collectors.partitioningBy(n -> n % 2 == 0, Collectors.counting()));\nprintln(stats.get(true) + \" \" + stats.get(false));\nvar text = \"\"\"\n    one\n    two\n    \"\"\";\nprintln(text.lines().map(l -> l.toUpperCase()).collect(Collectors.joining(\"+\")));\nprintln(2 ^^ 5 ^ 1);\n", "(7.0, 10.0)\n11.0\n4 2\nzero\n12\n[[1,2],[3,4],[5]]\n5 5\nONE+TWO\n33\n");
    }

    @Test
    public void dialectV1LocalClassesAreDeclaredInAFunctionBody() {
        expect("@dialect prelude;\nfun Runnable make(String msg) {\n    var Int n = 3;\n    type Local(String m) : Runnable { fun void run() { println(m + n); } }\n    return Local(msg);\n}\nmake(\"hi\").run();\n", "hi3\n");
        expect("@dialect prelude;\nimport java.util.*;\n@abstract type Step(String label) { fun abstract Int apply(Int x); }\nfun Int pipeline(Int start) {\n    var Int bonus = 5;\n    type Add(Int k) : Step(\"add\") { fun Int apply(Int x) -> x + k + bonus; }\n    type Twice() : Step(\"twice\") { fun Int apply(Int x) -> x * 2; }\n    var steps = List.of(Add(1), Twice(), Add(10));\n    var Int v = start;\n    for (s : steps) { v = s.apply(v); }\n    return v;\n}\nfun String describe() {\n    type Add(String s) { fun String show() -> \"add:\" + s; }\n    return Add(\"x\").show();\n}\nprintln(pipeline(1));\nprintln(describe());\n", "29\nadd:x\n");
    }

    @Test
    public void aSubclassInstanceReachesTheFieldsOfItsParent() {
        expect("@dialect prelude;\ntype A(String id, Int n) { }\ntype B(Int rate) : A(\"x\", 1) { }\nvar b = B(10);\nb.n = b.n + 1;\nprintln(b.id + b.n + b.rate);", "x210\n");
    }

    @Test
    public void dialectV1CallStyleAnonymousClass() {
        expect("@dialect prelude;\nimport java.util.*;\nfun Runnable make(String msg) {\n    var Int n = 0;\n    return Runnable() { fun void run() { n++; println(msg + n); } };\n}\nvar r = make(\"go\");\nr.run(); r.run();\nComparator<String> byLen = Comparator<String>() { fun Int compare(String a, String b) -> a.length() - b.length(); };\nvar l = ArrayList<String>(List.of(\"ccc\", \"a\", \"bb\"));\nl.sort(byLen);\nprintln(l);\n", "go1\ngo2\n[a,bb,ccc]\n");
    }

    @Test
    public void aCapturedParameterThatIsAssignedLivesInACell() {
        expect("@dialect prelude;\nfun Runnable counter(Int start) {\n    return new Runnable() { fun void run() { start += 2; println(start); } };\n}\nfun Int total(List<Int> xs, Int acc) {\n    xs.forEach(x -> acc += x);\n    return acc;\n}\nvar r = counter(10);\nr.run(); r.run();\nprintln(total(List.of(1, 2, 3), 100));\n", "12\n14\n106\n");
    }

    @Test
    public void dialectV1UserPrefixAndPostfixOperatorSymbols() {
        expect("@dialect prelude;\ntype Bits(Int v) {\n    def op Bits (~~ this) { return Bits(0 - v); }\n    def op Bits (## this) { return Bits(v * 100); }\n    def op Bits (this +++ Bits o) { return Bits(v + o.v); }\n    def op Bits (this ??? ) { return Bits(v + 1); }\n}\nvar b = Bits(5);\nprintln((~~ b).v);\nprintln((## b).v);\nprintln((b +++ ~~b +++ b).v);\nprintln((b ???).v);\n", "-5\n500\n5\n6\n");
    }

    @Test
    public void dialectV1SyntaxPackWithAJavaHook() {
        expect("@dialect prelude;\ndef syntax \"test-shout\";\nprintln(shout \"hello\" + \"!\");", "HELLO!\n");
    }

    @Test
    public void dialectV1SyntaxFormsAreHygienicAndCheckThePackVersion() {
        // each expansion gets its own `\\$t`
        expect("@dialect prelude;\n"
                + "def syntax swap { swap \\a:id and \\b:id } => { var \\$t = \\a; \\a = \\b; \\b = \\$t; };\n"
                + "var t = 1; var u = 2;\nswap t and u;\nswap u and t;\nswap t and u;\nprintln(t + \" \" + u);", "2 1\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\ndef syntax \"query#9.9.9\";\nprintln(1);");
        Assertions.assertTrue(r.ok(), r.toString());// the test pack query.hl declares no @version: any version is accepted
    }

    @Test
    public void dialectV1SyntaxPackFromAJar() throws Exception {
        java.nio.file.Path jar = java.nio.file.Files.createTempFile("hlpack", ".jar");
        try (java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(java.nio.file.Files.newOutputStream(jar))) {
            out.putNextEntry(new java.util.zip.ZipEntry("META-INF/hl/syntax/zap.hl"));
            out.write("// @version 2.1\ndef syntax zap { zap \\x } => { (\\x + 1000) };".getBytes());
            out.closeEntry();
        }
        System.setProperty("hl.syntax.jars", jar.toString());
        try {
            expect("@dialect prelude;\ndef syntax \"my.org:zap#2.1\";\nprintln(zap 5);", "1005\n");
            RunHelper.Result r = RunHelper.run("@dialect prelude;\ndef syntax \"my.org:zap#9.9\";\nprintln(zap 5);");
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("asks for version 9.9"), r.errors);
        } finally {
            System.clearProperty("hl.syntax.jars");
        }
    }

    @Test
    public void dialectV1TenthProjectParserWithLocalClassesAndBoxedCaptures() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\nimport java.util.stream.*;\n\n// a tiny expression language: tokens, parser with local classes, evaluator with anonymous visitors\n@enum type Kind { NUM, PLUS, TIMES, LP, RP }\ntype Token(Kind kind, String text);\n\nfun List<Token> lex(String src) {\n    var out = ArrayList<Token>();\n    var Int i = 0;\n    while (i < src.length()) {\n        var Char c = src.charAt(i);\n        if (Character.isWhitespace(c)) { i++; continue; }\n        if (Character.isDigit(c)) {\n            var Int j = i;\n            while (j < src.length() && Character.isDigit(src.charAt(j))) { j++; }\n            out.add(Token(Kind.NUM, src.substring(i, j)));\n            i = j;\n            continue;\n        }\n        switch (c) {\n            case '+' -> out.add(Token(Kind.PLUS, \"+\"));\n            case '*' -> out.add(Token(Kind.TIMES, \"*\"));\n            case '(' -> out.add(Token(Kind.LP, \"(\"));\n            case ')' -> out.add(Token(Kind.RP, \")\"));\n            default -> throw IllegalArgumentException(\"bad char \" + c);\n        }\n        i++;\n    }\n    return out;\n}\n\n@interface type Node { fun Int eval(); }\n\nfun Node parse(List<Token> toks) {\n    var Int pos = 0;\n    type Num(Int v) : Node { fun Int eval() -> v; }\n    type Bin(Node l, Node r, Boolean times) : Node {\n        fun Int eval() -> times ? l.eval() * r.eval() : l.eval() + r.eval();\n    }\n    Supplier<Node> expr = null;\n    Supplier<Node> primary = () -> {\n        var t = toks.get(pos);\n        pos++;\n        if (t.kind == Kind.LP) {\n            var n = expr.get();\n            pos++;\n            return n;\n        }\n        return Num(Integer.parseInt(t.text));\n    };\n    Supplier<Node> term = () -> {\n        var Node left = primary.get();\n        while (pos < toks.size() && toks.get(pos).kind == Kind.TIMES) { pos++; left = Bin(left, primary.get(), true); }\n        return left;\n    };\n    expr = () -> {\n        var Node left = term.get();\n        while (pos < toks.size() && toks.get(pos).kind == Kind.PLUS) { pos++; left = Bin(left, term.get(), false); }\n        return left;\n    };\n    return expr.get();\n}\n\nfor (src in List.of(\"1 + 2 * 3\", \"(1 + 2) * 3\", \"2 * (3 + 4) * 5\")) {\n    println(src + \" = \" + parse(lex(src)).eval());\n}\ntry { lex(\"1 $ 2\"); } catch (IllegalArgumentException e) { println(e.getMessage()); }\nvar counts = lex(\"1 + 2 * (3 + 4)\").stream().collect(Collectors.groupingBy(t -> t.kind, TreeMap::new, Collectors.counting()));\nprintln(counts);\n", "1 + 2 * 3 = 7\n(1 + 2) * 3 = 9\n2 * (3 + 4) * 5 = 70\nbad char $\n{NUM:4,PLUS:2,TIMES:1,LP:1,RP:1}\n");
    }

    @Test
    public void positionsAfterASyntaxFormMapBackToTheRawText() {
        String raw = "@dialect prelude;\ndef syntax twice { twice \\x } => { ((\\x) * 2) };\nInt a = twice 21;   Int marker = 5;\nprintln(a + marker);";
        java.util.List<net.hl.compiler.parser.HDialectV1.MappedText> maps = new java.util.ArrayList<>();
        java.util.List<String> out = net.hl.compiler.stages.HStage01Parser.preprocessSourceTexts(java.util.Collections.singletonList(raw), maps, false);
        String expanded = out.get(0);
        int inRewritten = expanded.indexOf("marker");
        int inRaw = raw.indexOf("marker");
        Assertions.assertTrue(inRewritten > 0 && inRewritten != inRaw, "the expansion changed the offsets");
        Assertions.assertEquals(inRaw, maps.get(0).toOriginal(inRewritten));
        Assertions.assertEquals(inRewritten, maps.get(0).toRewritten(inRaw));
    }

    @Test
    public void dialectV1EleventhProjectNestedClassesStaticsWildcardsAndBoundedGenerics() {
        expect("@dialect prelude;\nimport java.util.*;\nimport java.util.function.*;\nimport java.util.stream.*;\n\n@interface type Shape {\n    fun Double area();\n    static fun Shape unit() -> Square(1.0);\n    fun String describe() -> String.format(\"%s %.1f\", getClass().getSimpleName(), area());\n}\ntype Square(Double side) : Shape { fun Double area() -> side * side; }\ntype Circle(Double r) : Shape { fun Double area() -> 3.0 * r * r; }\n\ntype Registry() {\n    static var Int count = 0;\n    @final static var String PREFIX = \"reg-\";\n    static fun String next() { count++; return PREFIX + count; }\n    type Entry(String id, Int weight);\n    var List<Entry> entries = ArrayList();\n    fun Entry add(Int w) { var e = Entry(next(), w); entries.add(e); return e; }\n}\n\nfun Double total(List<? extends Shape> shapes) {\n    var Double t = 0.0;\n    for (s : shapes) { t += s.area(); }\n    return t;\n}\n\nfun <K, V extends Comparable<V>> Optional<K> argMax(Map<K, V> m) {\n    K best = null;\n    V bv = null;\n    for (e : m.entrySet()) {\n        if (bv == null || e.getValue().compareTo(bv) > 0) { best = e.getKey(); bv = e.getValue(); }\n    }\n    return Optional.ofNullable(best);\n}\n\nfun String join(String sep, Object... parts) {\n    var sb = StringBuilder();\n    for (Object p : parts) { if (sb.length() > 0) sb.append(sep); sb.append(p); }\n    return sb.toString();\n}\n\nprintln(Shape.unit().describe());\nprintln(total(List.of(Square(2.0), Circle(1.0))));\nvar reg = Registry();\nreg.add(5); reg.add(9);\nprintln(reg.entries.stream().map(e -> e.id + \":\" + e.weight).collect(Collectors.joining(\",\")));\nprintln(Registry.count + Registry.PREFIX);\nvar scores = Map.of(\"a\", 3, \"b\", 9, \"c\", 5);\nprintln(argMax(scores).orElse(\"?\"));\nprintln(join(\"-\", 1, \"x\", 2.5, true));\nObject o = 42;\nString kind = switch (o) { case is Integer i if i > 40 -> \"big\"; case is Integer i -> \"small\"; default -> \"other\"; };\nprintln(kind);\nvar matrix = new ArrayList<List<Int>>();\nfor (i : 0..<3) { var row = ArrayList<Int>(); for (j : 0..<3) { row.add(i * j); } matrix.add(row); }\nprintln(matrix);\nprintln(matrix.stream().flatMap(r -> r.stream()).mapToInt(x -> x).max().getAsInt());\nLong big = Integer.MAX_VALUE;\nbig += 10;\nprintln(big);\nChar c = 'a';\nc += 2;\nprintln(c);\n", "Square 1.0\n7.0\nreg-1:5,reg-2:9\n2reg-\nb\n1-x-2.5-true\nbig\n[[0,0,0],[0,1,2],[0,2,4]]\n4\n2147483657\nc\n");
    }

    @Test
    public void dialectV1ForwardedPrimaryParametersAreNotRedeclared() {
        expect("@dialect prelude;\ntype A(String id, Int n) { fun void add(Int k) { n += k; } }\ntype B(String id, Int n, Int rate) : A(id, n) { fun void add(Int k) { super.add(k); n += k * rate / 100; } }\nvar b = B(\"x\", 100, 10);\nb.add(50);\nprintln(b.n + \" \" + b.rate);", "155 10\n");
    }

    @Test
    public void localeDirectiveSelectsTheTemplatePluralRuleTable() {
        String head = "@dialect prelude;\n@template type Sac<\\G> { fun String label() -> \"sac de \\{plural(G)}\"; }\n";
        expect(head + "type Personne();\nprintln(Sac<Personne>().label());", "sac de Personnes\n");
        expect("@dialect prelude;\n@locale(\"en\");\n@template type Sac<\\G> { fun String label() -> \"bag of \\{plural(G)}\"; }\ntype Box();\nprintln(Sac<Box>().label());", "bag of Boxes\n");
        expectSources("sac de Personnes\n",
                "def module \"g:m#1\" {\n  props { hl.locale = \"fr\" }\n}\n",
                "@dialect prelude;\n@template type Sac<\\G> { fun String label() -> \"sac de \\{plural(G)}\"; }\ntype Personne();\nprintln(Sac<Personne>().label());\n");
        expect("@dialect prelude;\n@plural(\"Gens\") type Personne();\n@template type Sac<\\G> { fun String label() -> \"sac de \\{plural(G)}\"; }\nprintln(Sac<Personne>().label());", "sac de Gens\n");
    }

    @Test
    public void syntaxFormExpansionHonorsResourceLimits() {
        System.setProperty("hl.syntax.maxApplications", "1");
        try {
            RunHelper.Result r = RunHelper.run("@dialect prelude;\ndef syntax twice { twice \\x } => { ((\\x) * 2) };\n"
                    + "println(twice 1);\nprintln(twice 2);\n");
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("HL-E-SYNTAX-LIMIT"), r.errors);
        } finally {
            System.clearProperty("hl.syntax.maxApplications");
        }
        System.setProperty("hl.syntax.maxDepth", "1");
        try {
            RunHelper.Result r = RunHelper.run("@dialect prelude;\ndef syntax loop { loop \\x } => { loop (\\x) };\nprintln(loop 1);\n");
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("HL-E-SYNTAX-LIMIT"), r.errors);
        } finally {
            System.clearProperty("hl.syntax.maxDepth");
        }
        System.setProperty("hl.syntax.maxSize", "20");
        try {
            RunHelper.Result r = RunHelper.run("@dialect prelude;\ndef syntax wide { wide \\x } => { ((\\x) * 2 + (\\x) * 3) };\nprintln(wide 1);\n");
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("HL-E-SYNTAX-LIMIT"), r.errors);
        } finally {
            System.clearProperty("hl.syntax.maxSize");
        }
        expect("@dialect prelude;\ndef syntax twice { twice \\x } => { ((\\x) * 2) };\nprintln(twice 21);\n", "42\n");
    }

    @Test
    public void importSelectorsActivateTheSelectedPackage() {
        expectSources("ok\n",
                "@dialect prelude;\ndef package lib;\ntype Thing(Int n) { fun String show() -> \"ok\"; }\n",
                "@dialect prelude;\ndef package app;\nimport lib.@(types);\n"
                        + "import java.util.@(types);\nvar xs = ArrayList<String>();\nxs.add(Thing(1).show());\nprintln(xs.get(0));\n");
    }

    @Test
    public void dialectV1TemplateSplicesMustProduceValidIdentifiers() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\n@template type Bad<\\T> { fun String \\{lower(\"bad name\")}() -> \"x\"; }\n"
                + "type X();\nprintln(Bad<X>().hashCode());\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-TPL-BAD-NAME"), r.errors);
        expect("@dialect prelude;\n@template type Good<\\T> { fun String \\{lower(\"goodName\")}() -> \"ok\"; }\ntype X();\nprintln(Good<X>().goodname());", "ok\n");
    }

    @Test
    public void dialectV1ConversionSpecificityAmbiguityAndNoChains() {
        String apple = "type Apple(Int n) { fun String toString() -> \"Apple(\" + n + \")\"; }\n";
        expect("@dialect prelude;\n" + apple
                + "@implicit fun Apple of(Int n) -> Apple(n + 1);\n"
                + "@implicit fun Apple of(Long n) -> Apple((Int) n + 2);\n"
                + "Apple a = 5;\nApple b = 5L;\nprintln(a + \" \" + b);\n", "Apple(6) Apple(7)\n");
        expect("@dialect prelude;\n" + apple
                + "@implicit fun Apple of(Long n) -> Apple((Int) n + 2);\n"
                + "Apple a = 5;\nprintln(a);\n", "Apple(7)\n");
        RunHelper.Result ambiguous = RunHelper.run("@dialect prelude;\n"
                + "@interface type A { }\n@interface type B { }\ntype AB() : A, B;\n" + apple
                + "@implicit fun Apple of(A a) -> Apple(1);\n@implicit fun Apple of(B b) -> Apple(2);\n"
                + "Apple a = AB();\nprintln(a);\n");
        Assertions.assertFalse(ambiguous.ok(), ambiguous.toString());
        Assertions.assertTrue(ambiguous.errors.contains("HL-E-CONVERSION-AMBIGUOUS"), ambiguous.errors);
        RunHelper.Result chain = RunHelper.run("@dialect prelude;\ndefine package x;\n"
                .replace("define package x;\n", "")
                + "type Braid(Int n);\ntype Cart();\n"
                + "@implicit fun Braid of(Int n) -> Braid(n);\n@implicit fun Cart of(Braid b) -> Cart();\n"
                + "Cart c = 5;\nprintln(c);\n");
        Assertions.assertFalse(chain.ok(), chain.toString());
        Assertions.assertTrue(chain.errors.contains("HL-E-CONVERSION"), chain.errors);
    }

    @Test
    public void dialectV1FactoryAndImplicitDeclarationsWork() {
        String head = "@dialect prelude;\ntype Apple(Int size) { fun String toString() -> \"Apple(\" + size + \")\"; }\n";
        expect(head + "@factory fun Apple of(Int size) -> Apple(size * 2);\nvar a = Apple(3);\nprintln(a);\n", "Apple(6)\n");
        expect(head + "@factory fun Apple of(Int size) -> Apple(size * 3);\nfun Int take(Apple a) -> a.size;\n"
                + "println(Apple(2).size + \" \" + take(Apple(3)));\n", "6 9\n");
        expect(head + "@factory fun Apple of(Int size) -> Apple(size * 2);\nprintln(Apple.of(4));\n", "Apple(8)\n");
        expect(head + "@implicit fun Apple of(Int size) -> Apple(size * 2);\nprintln(Apple.of(4));\n", "Apple(8)\n");
        expect(head + "@implicit fun Apple of(Int size) -> Apple(size * 2);\nfun void main() { Apple a = 5; println(a); }\n", "Apple(10)\n");
        expect(head + "@implicit fun Apple of(Int size) -> Apple(size * 2);\nfun Int take(Apple a) -> a.size;\nprintln(take(5));\n", "10\n");
        RunHelper.Result hidden = RunHelper.runSources(
                "@dialect prelude;\ndef package lib;\ntype Apple(Int size) { fun String toString() -> \"Apple(\" + size + \")\"; }\n",
                "@dialect prelude;\ndef package ext;\nimport lib.Apple;\ntype Ext();\n@factory fun Apple of(Int size) -> Apple(size * 2);\n",
                "@dialect prelude;\ndef package app;\nimport lib.Apple;\nprintln(Apple(3));\n");
        Assertions.assertTrue(hidden.ok(), hidden.toString());
        Assertions.assertEquals("Apple(3)\n", hidden.stdout, hidden.toString());
        RunHelper.Result imported = RunHelper.runSources(
                "@dialect prelude;\ndef package lib;\ntype Apple(Int size) { fun String toString() -> \"Apple(\" + size + \")\"; }\n",
                "@dialect prelude;\ndef package ext;\nimport lib.Apple;\ntype Ext();\n@factory fun Apple of(Int size) -> Apple(size * 2);\n",
                "@dialect prelude;\ndef package app;\nimport lib.Apple;\nimport ext.*;\nprintln(Apple(3));\n");
        Assertions.assertTrue(imported.ok(), imported.toString());
        Assertions.assertEquals("Apple(6)\n", imported.stdout, imported.toString());
        String ctor = "@dialect prelude;\ntype Apple(Int size) {\n"
                + "  @implicit fun this(String s) -> this(Integer.parseInt(s));\n"
                + "  fun String toString() -> \"Apple(\" + size + \")\";\n"
                + "}\nApple a = \"42\";\nprintln(a);\n";
        expect(ctor, "Apple(42)\n");
    }

    @Test
    public void dialectV1TypeSplicesExposeSimpleMangledAndFullNames() {
        expect("@dialect prelude;\n@template type Namer<\\T> {\n"
                + "  fun String \\{T.mangled}() -> \"mangled\";\n"
                + "  fun String \\{T.simpleName}() -> \"simple\";\n"
                + "  \\if (T.fullName == \"List<C>\") { fun String full() -> \"full\"; }\n"
                + "}\n"
                + "type C();\n"
                + "var n = Namer<List<C>>();\n"
                + "println(n.List_C() + \" \" + n.List() + \" \" + n.full());\n",
                "mangled simple full\n");
        expect("@dialect prelude;\n@template type Box<\\T> { fun String name() -> \"box\"; }\ntype X();\nprintln(Box<X>().name());",
                "box\n");
    }

    @Test
    public void dialectV1TemplateSpecializationSelectsMostSpecificDeclaration() {
        String general = "@template type Vec<\\T, Int N> {\n"
                + "  fun String kind() -> \"general \\{T}\";\n"
                + "  fun Int cap() -> N;\n"
                + "}\n";
        String specialized = "@specialize type Vec<Bool, Int N> {\n"
                + "  fun String special() -> \"bool-\" + N;\n"
                + "}\n";
        expect("@dialect prelude;\n" + general + specialized
                + "var v1 = Vec<Int, 3>();\nvar v2 = Vec<Bool, 4>();\n"
                + "println(v1.kind() + \" \" + v1.cap());\nprintln(v2.special());\n",
                "general Integer 3\nbool-4\n");
        RunHelper.Result ambiguous = RunHelper.run("@dialect prelude;\n"
                + "@specialize type Vec<Bool, Int N> { fun String a() -> \"a\"; }\n"
                + "@specialize type Vec<Bool, Int M> { fun String b() -> \"b\"; }\n"
                + "println(Vec<Bool, 2>().a());\n");
        Assertions.assertFalse(ambiguous.ok(), ambiguous.toString());
        Assertions.assertTrue(ambiguous.errors.contains("HL-E-TPL-SPECIALIZE"), ambiguous.errors);
    }

    @Test
    public void dialectV1TemplateConceptConstraintsAreCheckedAtInstantiation() {
        String head = "@dialect prelude;\n@concept Addable<T> { fun T +(T) }\n"
                + "type Money(Int c) { def op Money (this + Money o) -> Money(c + o.c); }\n"
                + "type Plain(Int c);\n"
                + "@template type Sum<\\T : Addable> { fun String tag() -> \"addable\"; }\n";
        expect(head + "println(Sum<Money>().tag());\n", "addable\n");
        RunHelper.Result r = RunHelper.run(head + "println(Sum<Plain>().tag());\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-TPL-CONCEPT"), r.errors);
        String methodHead = "@dialect prelude;\n@concept Named<T> { fun String label() }\n"
                + "type User(String n) { fun String label() -> n; }\n"
                + "type Plain();\n@template type Show<\\T : Named> { fun String show(T t) -> t.label(); }\n";
        expect(methodHead + "println(Show<User>().show(User(\"ann\")));\n", "ann\n");
        RunHelper.Result m = RunHelper.run(methodHead + "println(Show<Plain>().show(Plain()));\n");
        Assertions.assertFalse(m.ok(), m.toString());
        Assertions.assertTrue(m.errors.contains("HL-E-TPL-CONCEPT"), m.errors);
    }

    @Test
    public void dialectV1TemplateExpansionHonorsResourceLimits() {
        String many = "@dialect prelude;\n@template type Box<\\T> { fun String tag() -> \"box\"; }\n"
                + "type A(); type B(); type C();\nvar a = Box<A>(); var b = Box<B>(); var c = Box<C>();\n"
                + "println(a.tag() + b.tag() + c.tag());\n";
        System.setProperty("hl.template.maxInstances", "2");
        try {
            RunHelper.Result r = RunHelper.run(many);
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("HL-E-TPL-LIMIT"), r.errors);
        } finally {
            System.clearProperty("hl.template.maxInstances");
        }
        String chained = "@dialect prelude;\n@template type Inner<\\T> { fun String tag() -> \"inner\"; }\n"
                + "@template type Outer<\\T> { var Inner<\\T> inner(); }\ntype C();\nvar o = Outer<C>();\nprintln(o.inner.tag());\n";
        System.setProperty("hl.template.maxDepth", "1");
        try {
            RunHelper.Result r = RunHelper.run(chained);
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("HL-E-TPL-LIMIT"), r.errors);
        } finally {
            System.clearProperty("hl.template.maxDepth");
        }
        System.setProperty("hl.template.maxSize", "40");
        try {
            RunHelper.Result r = RunHelper.run("@dialect prelude;\n@template type Big<\\T> { fun String longName() -> \"some long body text\"; }\ntype C();\nprintln(Big<C>().longName());\n");
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("HL-E-TPL-LIMIT"), r.errors);
        } finally {
            System.clearProperty("hl.template.maxSize");
        }
        System.setProperty("hl.template.maxIterations", "2");
        try {
            RunHelper.Result r = RunHelper.run("@dialect prelude;\nfun Int n() {\n  var s = 0;\n"
                    + "  \\for (i : [1, 2, 3]) { s += i; }\n  return s;\n}\nprintln(n());\n");
            Assertions.assertFalse(r.ok(), r.toString());
            Assertions.assertTrue(r.errors.contains("HL-E-TPL-LIMIT"), r.errors);
        } finally {
            System.clearProperty("hl.template.maxIterations");
        }
        expect("@dialect prelude;\n@template type Box<\\T> { fun String tag() -> \"box\"; }\ntype A();\nprintln(Box<A>().tag());", "box\n");
    }

    @Test
    public void dialectV1TemplateNameFunctionsBuildIdentifiers() {
        expect("@dialect prelude;\n@template type Namer<\\T> {\n"
                + "  fun String \\{lower(T)}() -> \"lower\";\n"
                + "  fun String \\{upper(T)}() -> \"upper\";\n"
                + "  fun String \\{capitalize(\"name\")}() -> \"cap\";\n"
                + "  fun String \\{camel(\"user_profile\")}() -> \"camel\";\n"
                + "  fun String \\{snake(\"userProfile\")}() -> \"snake\";\n"
                + "  fun String \\{camel(snake(\"orderItem\"))}() -> \"round\";\n"
                + "}\n"
                + "type User();\n"
                + "var n = Namer<User>();\n"
                + "println(n.user() + \" \" + n.USER() + \" \" + n.Name() + \" \" + n.userProfile() + \" \" + n.user_profile() + \" \" + n.orderItem());\n",
                "lower upper cap camel snake round\n");
    }

    @Test
    public void dialectV1TemplateParameterPacksExpandGeneratedMembers() {
        expect("@dialect prelude;\n@template type Service<T...> {\n"
                + "  \\for (U : T) { fun U create\\{U}(U u) -> u; }\n"
                + "}\n"
                + "type User(String name);\n"
                + "type Order(String id);\n"
                + "var s = Service<User, Order>();\n"
                + "println(s.createUser(User(\"ann\")).name);\n"
                + "println(s.createOrder(Order(\"o1\")).id);\n",
                "ann\no1\n");
    }

    @Test
    public void dialectV1TemplateBoundIsChecked() {
        String head = "@dialect prelude;\n@abstract type Entity(@final String id);\ntype Cust(String id) : Entity(id);\ntype Plain(String id);\n"
                + "@template type Repo<\\E : Entity> { fun String kind() -> \"repo of \\{E}\"; }\n";
        expect(head + "println(Repo<Cust>().kind());", "repo of Cust\n");
        RunHelper.Result r = RunHelper.run(head + "println(Repo<Plain>().kind());");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-TEMPLATE-BOUND"), r.errors);
    }

    @Test
    public void dialectV1TuplePatternsAndTupleTypes() {
        expect("@dialect prelude;\nfun (Int, Int) pt(Int a, Int b) -> (a, b);\nfun String where(Tuple p) {\n"
                + "    return switch (p) { case (0, 0) -> \"origin\"; case (0, _) -> \"y-axis\"; case (1..5, _) -> \"near\"; default -> \"far\"; };\n}\n"
                + "println(where(pt(0, 0))); println(where(pt(0, 9))); println(where(pt(3, 1))); println(where(pt(9, 9)));",
                "origin\ny-axis\nnear\nfar\n");
    }

    @Test
    public void dialectV1TuplePatternBindings() {
        expect("@dialect prelude;\nfun (Int, Int) pt(Int a, Int b) -> (a, b);\nfun void show(Object p) {\n"
                + "    switch (p) { case (0, Int y) -> { println(\"axis \" + y); } case (Int x, Int y) -> { println(\"pt \" + (x + y)); } }\n}\n"
                + "show(pt(0, 7)); show(pt(2, 3));",
                "axis 7\npt 5\n");
    }

    @Test
    public void mixedSwitchClauseFormsAreRejected() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\nvar Int x = 1;\nswitch (x) { case 1 -> println(\"a\"); case 2: println(\"b\"); default -> println(\"d\"); }\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-SWITCH-MIXED"), r.errors);
    }

    @Test
    public void dialectV1SwitchExpressionArmWithoutValueIsRejected() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\nfun Int f(Int k) { return switch (k) { case 1: println(\"x\"); default: yield 2; }; }\nprintln(f(1));\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NO-YIELD"), r.errors);
    }

    @Test
    public void switchSubjectParenthesesAreOptional() {
        expect("@dialect prelude;\nvar Int x = 3;\n"
                + "var String r = switch x { case 1 -> \"one\"; case 3 -> \"three\"; default -> \"other\"; };\n"
                + "println(r);\nprintln(switch { if x > 2 -> \"big\"; default -> \"small\"; });",
                "three\nbig\n");
    }

    @Test
    public void switchTypePatternBindingsMustBeConsistent() {
        expect("@dialect prelude;\nfun String f(Object o) -> switch (o) { case is Integer | String -> \"value\"; default -> \"other\"; };\n"
                + "println(f(3) + f(\"a\") + f(1.0));", "valuevalueother\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\nfun String f(Object o) -> switch (o) { case is Integer | String i -> \"value\"; default -> \"other\"; };\nprintln(1);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-SWITCH-PATTERN"), r.errors);
    }

    @Test
    public void enumSwitchSupportsCommaSeparatedLabels() {
        expect("@dialect prelude;\n@enum type Color { RED, GREEN, BLUE }\n"
                + "fun String label(Color c) -> switch (c) { case Color.RED, Color.BLUE -> \"warm\"; default -> \"green\"; };\n"
                + "var String s = \"\";\nswitch (Color.BLUE) { case Color.RED, Color.BLUE: s = \"rb\"; break; default: s = \"other\"; }\n"
                + "println(label(Color.RED) + \" \" + label(Color.GREEN) + \" \" + s);",
                "warm green rb\n");
    }

    @Test
    public void finalMethodCannotBeOverridden() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\ntype Base() { @final fun Int f(Int x) -> x; }\n"
                + "type Child() : Base() { fun Int f(Int x) -> x + 1; }\nprintln(Child().f(1));\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-FINAL-OVERRIDE"), r.errors);
        expect("@dialect prelude;\ntype Base() { @final fun Int f(Int x) -> x; }\n"
                + "type Child() : Base() { @final fun Int g(Int x) -> x + 1; }\nprintln(Child().g(1));\n", "2\n");
    }

    @Test
    public void dialectV1SwitchExpressionRequiresADefaultArm() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\nfun Int f(Int k) { return switch (k) { case 1 -> 10; case 2 -> 20; }; }\nprintln(f(1));\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-NO-DEFAULT"), r.errors);
        expect("@dialect prelude;\nfun Int f(Int k) -> switch (k) { case 1 -> 10; default -> 0; };\nprintln(f(1));", "10\n");
        expect("@dialect prelude;\n@enum type E { A, B; fun Int f() -> switch (this) { case A -> 1; case B -> 2; }; }\nprintln(E.A.f());", "1\n");
        RunHelper.Result incomplete = RunHelper.run("@dialect prelude;\n@enum type E { A, B; fun Int f() -> switch (this) { case A -> 1; }; }\nprintln(E.A.f());\n");
        Assertions.assertFalse(incomplete.ok(), incomplete.toString());
        Assertions.assertTrue(incomplete.errors.contains("HL-E-NO-DEFAULT"), incomplete.errors);
    }

    @Test
    public void anExtensionIsWiredByImportingItsPackage() {
        expect("@dialect prelude;\nimport net.hl.lang.*;\n@demo type D(Int a, Int b);\nprintln(D(1, 2).demo());\n", "demo of D with 2 fields\n");
        RunHelper.Result r = RunHelper.run("@dialect prelude;\n@demo type D(Int a, Int b);\nprintln(D(1, 2).demo());\n");
        Assertions.assertFalse(r.ok(), "without the import the annotation does nothing: " + r);
    }

    @Test
    public void overrideMustNameAnInheritedMethodAndIsCheckedInBothDialects() {
        expect("@dialect prelude;\ntype Base() { fun Int f(Int x) -> x; }\ntype Child() : Base() { @override fun Int f(Int x) -> x + 1; }\nprintln(Child().f(1));", "2\n");
        expect("@dialect prelude;\n@interface type Named { fun String name(); }\ntype P() : Named { @override fun String name() -> \"p\"; }\nprintln(P().name());", "p\n");
        expect("@dialect prelude;\ntype T() { @override fun String toString() -> \"T!\"; }\nprintln(T());", "T!\n");
        expect("class A { fun int f(int x) -> x; }\nclass B : A { @override fun int f(int x) -> x + 2; }\nprintln(B().f(1));", "3\n");

        RunHelper.Result missing = RunHelper.run("@dialect prelude;\ntype Base() { fun Int f(Int x) -> x; }\n"
                + "type Child() : Base() { @override fun Int g(Int x) -> x; }\nprintln(Child().g(1));\n");
        Assertions.assertFalse(missing.ok(), missing.toString());
        Assertions.assertTrue(missing.errors.contains("HL-E-NOT-OVERRIDE"), missing.errors);

        RunHelper.Result wrong = RunHelper.run("@dialect prelude;\ntype Base() { fun Int f(Int x) -> x; }\n"
                + "type Child() : Base() { @override fun Int f(String x) -> 0; }\nprintln(Child().f(\"x\"));\n");
        Assertions.assertFalse(wrong.ok(), wrong.toString());
        Assertions.assertTrue(wrong.errors.contains("HL-E-NOT-OVERRIDE"), wrong.errors);

        RunHelper.Result ctor = RunHelper.run("@dialect prelude;\ntype Bad() { @override fun this() { } }\n");
        Assertions.assertFalse(ctor.ok(), ctor.toString());
        Assertions.assertTrue(ctor.errors.contains("HL-E-NOT-OVERRIDE"), ctor.errors);

        RunHelper.Result javaStyle = RunHelper.run("@dialect prelude;\ntype Base() { fun Int f() -> 1; }\n"
                + "type Child() : Base() { @Override fun Int g() -> 2; }\nprintln(Child().g());\n");
        Assertions.assertFalse(javaStyle.ok(), javaStyle.toString());
        Assertions.assertTrue(javaStyle.errors.contains("HL-E-NOT-OVERRIDE"), javaStyle.errors);
    }

    @Test
    public void constAndImmutableRejectMutableUserDeclaredTypes() {
        expect("@dialect prelude;\n@immutable type Money(Int cents) { }\n@const Money m = Money(2);\nprintln(m.cents);", "2\n");
        expect("@dialect prelude;\n@value type Point(Int x, Int y);\n@const Point p = Point(1, 2);\nprintln(p.x + p.y);", "3\n");
        expectSources("3\n",
                "@dialect prelude;\n@immutable type Money(Int cents);\n",
                "@dialect prelude;\n@const Money m = Money(3);\nprintln(m.cents);\n");

        RunHelper.Result badConst = RunHelper.run("@dialect prelude;\ntype Box(Int x);\n@const Box b = Box(1);\nprintln(b.x);\n");
        Assertions.assertFalse(badConst.ok(), badConst.toString());
        Assertions.assertTrue(badConst.errors.contains("HL-E-CONST"), badConst.errors);

        RunHelper.Result badField = RunHelper.run("@dialect prelude;\ntype Box(Int x);\n@immutable type Holder(Box b);\nprintln(1);\n");
        Assertions.assertFalse(badField.ok(), badField.toString());
        Assertions.assertTrue(badField.errors.contains("HL-E-IMMUTABLE"), badField.errors);

        expect("@dialect prelude;\n@immutable type Money(Int cents);\ntype Alias = Money;\n@const Alias m = Money(1);\n@const var n = Money(2);\nprintln(m.cents + n.cents);", "3\n");
        RunHelper.Result aliasBad = RunHelper.run("@dialect prelude;\ntype Box(Int x);\ntype Alias = Box;\n@const Alias b = Box(1);\nprintln(1);\n");
        Assertions.assertFalse(aliasBad.ok(), aliasBad.toString());
        Assertions.assertTrue(aliasBad.errors.contains("HL-E-CONST"), aliasBad.errors);
        RunHelper.Result inferredBad = RunHelper.run("@dialect prelude;\ntype Box(Int x);\n@const var b = Box(1);\nprintln(1);\n");
        Assertions.assertFalse(inferredBad.ok(), inferredBad.toString());
        Assertions.assertTrue(inferredBad.errors.contains("HL-E-CONST"), inferredBad.errors);
        RunHelper.Result aliasFieldBad = RunHelper.run("@dialect prelude;\ntype Box(Int x);\ntype Alias = Box;\n@immutable type Holder(Alias b);\nprintln(1);\n");
        Assertions.assertFalse(aliasFieldBad.ok(), aliasFieldBad.toString());
        Assertions.assertTrue(aliasFieldBad.errors.contains("HL-E-IMMUTABLE"), aliasFieldBad.errors);
    }

    @Test
    public void immutableRefusesSettersAndBuilderRefusesCtorOnlyParameters() {
        RunHelper.Result r = RunHelper.run("@dialect prelude;\n@immutable type R(Int a) { fun void setA(Int v) { } }\nprintln(R(1).a);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-IMMUTABLE"), r.errors);
        r = RunHelper.run("@dialect prelude;\n@builder type B(@param Int a, Int b);\nprintln(B(1, 2).b);\n");
        Assertions.assertFalse(r.ok(), r.toString());
        Assertions.assertTrue(r.errors.contains("HL-E-BUILDER"), r.errors);
    }
}
