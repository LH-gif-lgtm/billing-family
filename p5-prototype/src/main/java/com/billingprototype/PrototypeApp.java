package com.billingprototype;

import static com.billingprototype.Model.Role;

import javafx.application.Application;
import javafx.stage.Stage;

public final class PrototypeApp extends Application {
    @Override public void start(Stage stage) {
        var session = new SyntheticSessionProvider();
        var scenarios = new SyntheticScenarioProvider();
        session.switchTo(Role.ADMIN);
        new Workbench(new SyntheticBusinessRepository(new SyntheticDataProvider(),
                new SyntheticPermissionProvider(), session, scenarios), session, scenarios)
                .attach(stage, 1440, 900);
    }

    public static void main(String[] args) { launch(args); }
}
