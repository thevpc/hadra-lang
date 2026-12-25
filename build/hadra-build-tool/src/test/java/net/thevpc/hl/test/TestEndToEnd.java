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
}
