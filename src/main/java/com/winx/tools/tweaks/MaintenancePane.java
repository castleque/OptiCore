package com.winx.tools.tweaks;

import com.winx.core.TaskRunner;
import com.winx.tools.cleaner.logic.DiskSpace;
import com.winx.tools.tweaks.logic.AdminScript;
import com.winx.tools.tweaks.logic.Maintenance;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/** «Обслуживание»: repair of system files and removal of old update files, both by Windows' own tools. */
final class MaintenancePane extends VBox {

    private final TweaksContext tc;
    private final AdminScript admin = new AdminScript(3 * 3600_000L); // an old HDD takes an hour and more
    private final Label repairStatus = Ui.status();
    private final Label cleanStatus = Ui.status();
    private final Button repair = Ui.button("ПРОВЕРИТЬ И ПОЧИНИТЬ", this::repair);
    private final Button clean = Ui.button("УБРАТЬ СТАРЫЕ ФАЙЛЫ", this::clean);

    MaintenancePane(TweaksContext tc) {
        super(14);
        this.tc = tc;
        getChildren().addAll(
                new Panel("Починка системных файлов", Ui.muted("Помогает, когда Windows вылетает, не открываются Параметры или "
                        + "не ставятся обновления. Windows сверит свои файлы с исправными и заменит повреждённые. Ваши файлы и программы "
                        + "не трогаются. Обычно 10–30 минут, может понадобиться интернет."), repair, repairStatus),
                new Panel("Старые файлы обновлений", Ui.muted("После обновлений Windows хранит прежние версии своих файлов. Она убирает "
                        + "их сама, но не сразу — здесь это можно сделать сейчас. Обычно 5–20 минут."), clean, cleanStatus));
    }

    private void repair() {
        if (!WinxDialog.confirm(getScene().getWindow(), "Починка системных файлов",
                "Windows проверит свои файлы и восстановит повреждённые (команды DISM и SFC). Обычно это 10–30 минут. "
                        + "Компьютером можно пользоваться, но не выключайте его. Остановить проверку из OptiCore нельзя.\n\n"
                        + "Windows спросит права администратора.", "Начать", false)) return;
        run("Починка Windows", repairStatus, (l, t) -> Maintenance.repair(admin, step(repairStatus)));
    }

    private void clean() {
        if (!WinxDialog.confirm(getScene().getWindow(), "Старые файлы обновлений",
                "Windows удалит прежние версии своих файлов, оставшиеся после обновлений. Вернуть их нельзя, но для работы они не нужны. "
                        + "Не выключайте компьютер, пока это идёт. Остановить уборку из OptiCore нельзя.\n\n"
                        + "Windows спросит права администратора.", "Убрать", false)) return;
        run("Старые файлы обновлений", cleanStatus, (l, t) -> Maintenance.cleanStore(admin, () -> DiskSpace.system().free(), step(cleanStatus)));
    }

    private static Consumer<String> step(Label status) {
        return s -> Platform.runLater(() -> status.setText(s));
    }

    private void run(String name, Label status, TaskRunner.Job<Maintenance.Verdict> job) {
        repair.setDisable(true);
        clean.setDisable(true);
        status.setText("Жду права администратора…");
        tc.change(this, name, job, (v, err) -> {
            repair.setDisable(false);
            clean.setDisable(false);
            if (v == null) {
                status.setText(err instanceof TaskRunner.BusyException ? "" : "[ ERR ] Не получилось: " + (err == null ? "ошибка" : err.getMessage()));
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
