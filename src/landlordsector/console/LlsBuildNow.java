package landlordsector.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.lazywizard.console.BaseCommand;
import org.lazywizard.console.Console;

import landlordsector.*;

/**
 * 2.7.0 (the author: "it would be nice if you gave me some more console commands like ls_ finish all building
 * construction"): lls_buildnow finishes every home and area upgrade being built, as if their work were done today.
 */
public class LlsBuildNow implements BaseCommand {
    @Override
    public CommandResult runCommand(String args, CommandContext context) {
        if (!context.isInCampaign()) return CommandResult.WRONG_CONTEXT;
        Construction c = Portfolio.get().construction();
        if (c.orders().isEmpty()) {
            Console.showMessage("Nothing is being built.");
            return CommandResult.SUCCESS;
        }
        List<String> names = new ArrayList<>();
        for (Order o : c.orders()) {
            o.done = o.work;
            names.add(o.label() + " on " + o.marketName);
        }
        // The daily pass finishes the first order of each queue: run it until every queue is empty.
        Random random = Lls.random();
        for (int i = 0; i < 1000 && !c.orders().isEmpty(); i++) {
            for (Order o : c.orders()) o.done = o.work;
            Builds.daily(random);
        }
        Console.showMessage("Finished " + names.size() + (names.size() == 1 ? " order: " : " orders: ")
                + String.join(", ", names) + ". New homes are up for sale (or yours, at Not for sale).");
        return CommandResult.SUCCESS;
    }
}
