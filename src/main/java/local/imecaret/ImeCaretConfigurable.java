package local.imecaret;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.util.SystemInfo;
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
        var form = FormBuilder.createFormBuilder()
                .addComponent(new JBLabel("中文 = 红色 ｜ 英文 = 绿色 ｜ Caps Lock = 黄色"));
        if (SystemInfo.isWindows) {
            form.addComponent(new JBLabel("通过 Windows TSF 读取小狼毫状态，无需 Rime 配置。"));
        } else if (SystemInfo.isMac) {
            form.addComponent(new JBLabel("鼠须管 Rime 状态文件"));
            form.addComponent(new JBLabel(RimeStateFile.defaultPath().toString()));
        }
        return form.addComponentFillVertically(new JPanel(), 0).getPanel();
    }

    @Override
    public boolean isModified() {
        return false;
    }

    @Override
    public void apply() {}
}
