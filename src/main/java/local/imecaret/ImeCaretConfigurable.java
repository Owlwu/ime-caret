package local.imecaret;

import com.intellij.openapi.options.Configurable;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;

import javax.swing.JComponent;
import javax.swing.JPanel;

public final class ImeCaretConfigurable implements Configurable {
    @Override
    public String getDisplayName() {
        return "IME Caret Color";
    }

    @Override
    public JComponent createComponent() {
        var path = RimeStateFile.defaultPath();
        return FormBuilder.createFormBuilder()
                .addComponent(new JBLabel("中文 = 红色 ｜ 英文 = 绿色 ｜ Caps Lock = 黄色"))
                .addComponent(new JBLabel("通过 Windows 小狼毫或 macOS 鼠须管上报状态。"))
                .addComponent(new JBLabel(path == null ? "未配置 Rime 状态文件路径" : path.toString()))
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    @Override
    public boolean isModified() {
        return false;
    }

    @Override
    public void apply() {}
}
