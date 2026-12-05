package local.imecaret;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;

/**
 * 设置界面：只展示状态文件路径与使用说明，不含可持久化选项。
 */
public class ImeCaretConfigurable implements Configurable {

    private JPanel panel;

    @Override
    public String getDisplayName() {
        return "IME Caret Color";
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            ImeStateService svc = ApplicationManager.getApplication().getService(ImeStateService.class);
            String path = svc == null ? "(unknown)" : svc.getStateFilePath();

            panel = FormBuilder.createFormBuilder()
                    .addComponent(new JBLabel("光标颜色："))
                    .addComponent(new JBLabel("　中文 = 红色　｜　英文 = 绿色　｜　CapsLock = 黄色"))
                    .addComponent(new JBLabel("　IdeaVim：Insert 模式为细竖线，Normal 模式为块状光标"))
                    .addSeparator()
                    .addComponent(new JBLabel("小狼毫状态文件："))
                    .addComponent(new JBLabel("　" + path))
                    .addComponent(new JBLabel("　由 rime 侧 lua 写入，插件只读监听，不做任何写入"))
                    .addComponentFillVertically(new JPanel(), 0)
                    .getPanel();
        }
        return panel;
    }

    @Override
    public boolean isModified() {
        return false;
    }

    @Override
    public void apply() {
        ImeStateService svc = ApplicationManager.getApplication().getService(ImeStateService.class);
        if (svc != null) {
            svc.reload();
        }
    }

    @Override
    public void disposeUIResources() {
        panel = null;
    }
}
