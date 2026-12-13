package landlordsector.console;

import org.lazywizard.console.BaseCommand;
import org.lazywizard.console.Console;

import com.fs.starfarer.api.campaign.econ.MarketAPI;

import landlordsector.*;

/**
 * 2.7.0: lls_families [number] shows or sets how many families look for a home on the colony of yours you are docked
 * at. They buy homes up for sale there at the month's end.
 */
public class LlsFamilies implements BaseCommand {
    @Override
    public CommandResult runCommand(String args, CommandContext context) {
        if (!context.isInCampaign()) return CommandResult.WRONG_CONTEXT;
        MarketAPI m = Lls.docked(context);
        if (m == null) return CommandResult.ERROR;
        if (!Builds.canBuildOn(m)) {
            Console.showMessage(m.getName() + " is not a colony of yours of size 3 or more.");
            return CommandResult.ERROR;
        }
        String[] w = Lls.words(args);
        if (w.length == 0) {
            Console.showMessage(Builds.families(m) + " families look for a home on " + m.getName() + ".");
            return CommandResult.SUCCESS;
        }
        Integer n = Lls.number(w[0], 0, 999, "The number of families");
        if (n == null) return CommandResult.ERROR;
        Portfolio.get().construction().families().put(m.getId(), n);
        Console.showMessage(n + (n == 1 ? " family looks" : " families look") + " for a home on " + m.getName()
                + " now.");
        return CommandResult.SUCCESS;
    }
}
