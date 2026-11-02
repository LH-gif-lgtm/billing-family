package com.billing.ui.shell;

import com.billing.ui.PageController;
import java.io.IOException;
import java.net.URL;
import java.util.EnumMap;
import java.util.Map;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 页面加载与缓存。
 *
 * <p>一次加载、反复复用：每次切换都重新解析 FXML 会让界面有可感的停顿，也会丢掉页面内的
 * 临时状态（例如筛选条件、选中的行）。数据的新鲜度由 {@link PageController#onShow()} 负责，
 * 而不是靠"每次重建页面"。
 *
 * <p>加载失败时把异常原样抛出，由调用方走统一错误路径（{@link com.billing.ui.UiErrors}）——
 * "某个页面加载不出来"必须是可见的，而不是显示一片空白。
 */
public final class PageLoader {

    private static final Logger log = LoggerFactory.getLogger(PageLoader.class);

    /** 控制器在页面根节点上的属性键（供 {@link #notifyShown} 与测试使用）。 */
    public static final String CONTROLLER_KEY = "billing.controller";

    private final Map<NavItem, Parent> cache = new EnumMap<>(NavItem.class);

    /** 加载（或取得已缓存的）页面；{@code item} 未实现时返回 null。 */
    public Parent load(NavItem item) {
        Parent cached = cache.get(item);
        if (cached != null) {
            return cached;
        }
        String fxmlPath = item.fxmlPath();
        if (fxmlPath == null) {
            return null;
        }
        URL resource = PageLoader.class.getResource(fxmlPath);
        if (resource == null) {
            throw new IllegalStateException("缺少界面文件：" + fxmlPath);
        }
        try {
            FXMLLoader loader = new FXMLLoader(resource);
            Parent root = loader.load();
            // 记下控制器：切换页面时据此刷新数据（见 notifyShown）
            root.getProperties().put(CONTROLLER_KEY, loader.getController());
            cache.put(item, root);
            log.info("已加载页面 {}（{}）", item.label(), fxmlPath);
            return root;
        } catch (IOException e) {
            // FXMLLoader 抛出的 LoadException 常常没有 message（真实原因在 cause 链里），
            // 因此这里把整条原因链拼出来：否则用户只会看到"页面加载失败"而毫无线索
            throw new IllegalStateException(String.format("页面「%s」加载失败：%s", item.label(),
                    describeCauseChain(e)), e);
        }
    }

    /** 把异常原因链拼成一行可读文本（含每一层的类型与说明）。 */
    private static String describeCauseChain(Throwable failure) {
        StringBuilder builder = new StringBuilder();
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth < 6) {
            if (depth > 0) {
                builder.append(" ← ");
            }
            String message = current.getMessage() == null ? "" : current.getMessage().strip();
            builder.append(current.getClass().getSimpleName());
            if (!message.isEmpty()) {
                builder.append(": ").append(message.replace('\n', ' '));
            }
            current = current.getCause();
            depth++;
        }
        return builder.toString();
    }

    /** 让已加载的页面刷新数据（未实现 {@link PageController} 的页面跳过）。 */
    public void notifyShown(NavItem item) {
        Parent root = cache.get(item);
        if (root == null) {
            return;
        }
        Object controller = root.getProperties().get(CONTROLLER_KEY);
        if (controller instanceof PageController pageController) {
            pageController.onShow();
        }
    }

    /** 页面即将被替换时通知控制器释放页面级监听器。 */
    public void notifyHidden(NavItem item) {
        Parent root = cache.get(item);
        if (root == null) {
            return;
        }
        Object controller = root.getProperties().get(CONTROLLER_KEY);
        if (controller instanceof PageController pageController) {
            pageController.onHide();
        }
    }

    /** 窗口重新获得焦点时通知当前页面检查外部数据变化。 */
    public void notifyWindowFocused(NavItem item) {
        Parent root = cache.get(item);
        if (root == null) {
            return;
        }
        Object controller = root.getProperties().get(CONTROLLER_KEY);
        if (controller instanceof PageController pageController) {
            pageController.onWindowFocused();
        }
    }

    /** 取已加载页面的控制器（供跨页面协作，如"从账单列表点编辑跳到记一笔"）。 */
    public java.util.Optional<Object> controllerOf(NavItem item) {
        Parent root = cache.get(item);
        return root == null ? java.util.Optional.empty()
                : java.util.Optional.ofNullable(root.getProperties().get(CONTROLLER_KEY));
    }

    /** 清除缓存（数据目录切换等需要重建界面的场景）。 */
    public void clear() {
        cache.clear();
    }
}
