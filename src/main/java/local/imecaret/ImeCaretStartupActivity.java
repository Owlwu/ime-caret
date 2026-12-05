package local.imecaret;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;

public final class ImeCaretStartupActivity implements ProjectActivity {
    @Override
    public Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        var app = ApplicationManager.getApplication();
        app.invokeLater(() -> app.getService(ImeCaretService.class).start(),
                ModalityState.any(), ignored -> project.isDisposed());
        return Unit.INSTANCE;
    }
}
