package com.winx.tools.tweaks;

import com.winx.core.TaskRunner;
import com.winx.tools.tweaks.logic.AdminScript;
import com.winx.tools.tweaks.logic.Maintenance;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** «Обслуживание»: repair of system files by Windows' own tools. Old update files (WinSxS) are in «Очистка». */
final class MaintenancePane extends VBox {

    private final TweaksContext tc;
    private final AdminScript admin = new AdminScript(3 * 3600_000L); // an old HDD takes an hour and more
    private final Label repairStatus = Ui.status();
    private final Button repair = Ui.button(tr("ПРОВЕРИТЬ И ПОЧИНИТЬ"), this::repair);

    MaintenancePane(TweaksContext tc) {
        super(14);
        this.tc = tc;
        getChildren().add(
                new Panel(tr("Починка системных файлов"), Ui.muted(tr("Помогает, когда Windows вылетает, не открываются Параметры или не ставятся обновления. Windows сверит свои файлы с исправными и заменит повреждённые. Ваши файлы и программы не трогаются. Обычно 10–30 минут, может понадобиться интернет.")), repair, repairStatus));
    }

    private void repair() {
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Починка системных файлов"),
                tr("Windows проверит свои файлы и восстановит повреждённые (команды DISM и SFC). Обычно это 10–30 минут. Компьютером можно пользоваться, но не выключайте его. Остановить проверку из OptiCore нельзя.\n\nWindows спросит права администратора."), tr("Начать"), false)) return;
        run(tr("Починка Windows"), repairStatus, (l, t) -> Maintenance.repair(admin, step(repairStatus)));
    }

    private static Consumer<String> step(Label status) {
        return s -> Platform.runLater(() -> status.setText(s));
    }

    /** Runs a long check or repair and puts its conclusion into words. */
    private void run(String name, Label status, TaskRunner.Job<Maintenance.Verdict> job) {
        repair.setDisable(true);
        status.setText(tr("Жду права администратора…"));
        tc.change(this, name, job, (v, err) -> {
            repair.setDisable(false);
            if (v == null) {
                status.setText(err instanceof TaskRunner.BusyException ? "" : tr("[ ERR ] Не получилось: {0}", err == null ? tr("ошибка") : err.getMessage()));
                return;
            }
            status.setText(switch (v.mark()) {
                case OK -> "[ OK ] ";
                case WARN -> "[ !! ] ";
                case ERROR -> "[ ERR ] ";
                case DECLINED -> "[ -- ] ";
            } + v.text());
            if (v.mark() != Maintenance.Mark.DECLINED) tc.log(name + ": " + v.text());
        });
    }
}
