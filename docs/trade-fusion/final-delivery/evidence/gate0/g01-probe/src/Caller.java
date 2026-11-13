package probe;

public final class Caller {
    public static void main(String[] args) {
        var callee = new Callee();
        System.out.println(callee.value(args.length));
    }
}
