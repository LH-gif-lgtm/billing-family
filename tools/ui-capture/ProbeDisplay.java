import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import javafx.stage.Screen;

/**
 * 显示环境探针（阶段三截图验收用，不属于产品代码）。
 *
 * <p>输出 AWT 与 JavaFX 两个层面看到的屏幕尺寸、DPI 与缩放比例。
 * 截图链路要求"JavaFX 窗口坐标"与"AWT Robot 坐标"落在同一个坐标系里，
 * 因此必须先确认两个实现是否都被系统 DPI 缩放虚拟化。
 */
public final class ProbeDisplay {

    public static void main(String[] args) {
        System.out.println("file.encoding      = " + System.getProperty("file.encoding"));
        System.out.println("native.encoding    = " + System.getProperty("native.encoding"));
        System.out.println("stdout.encoding    = " + System.getProperty("stdout.encoding"));
        System.out.println("sun.java2d.uiScale = " + System.getProperty("sun.java2d.uiScale"));
        System.out.println("glass.win.uiScale  = " + System.getProperty("glass.win.uiScale"));
        System.out.println("prism.allowhidpi   = " + System.getProperty("prism.allowhidpi"));

        java.awt.Dimension awt = Toolkit.getDefaultToolkit().getScreenSize();
        System.out.println("AWT screenSize     = " + awt.width + "x" + awt.height);
        var mode = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getDefaultScreenDevice().getDisplayMode();
        System.out.println("AWT displayMode    = " + mode.getWidth() + "x" + mode.getHeight()
                + " @" + mode.getRefreshRate() + "Hz bitDepth=" + mode.getBitDepth());
        System.out.println("AWT dpiAware prop  = " + System.getProperty("sun.java2d.dpiaware"));

        javafx.application.Platform.startup(() -> {
            Screen primary = Screen.getPrimary();
            System.out.println("FX screen dpi      = " + primary.getDpi());
            System.out.println("FX outputScale     = " + primary.getOutputScaleX()
                    + " / " + primary.getOutputScaleY());
            System.out.printf("FX bounds(logical) = %.0f,%.0f %.0fx%.0f%n",
                    primary.getBounds().getMinX(), primary.getBounds().getMinY(),
                    primary.getBounds().getWidth(), primary.getBounds().getHeight());
            System.out.printf("FX visualBounds    = %.0fx%.0f%n",
                    primary.getVisualBounds().getWidth(), primary.getVisualBounds().getHeight());
            javafx.application.Platform.exit();
        });
    }
}
