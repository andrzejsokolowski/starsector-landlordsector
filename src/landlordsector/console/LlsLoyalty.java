package landlordsector.console;

import java.util.ArrayList;
import java.util.List;

import org.lazywizard.console.BaseCommand;
import org.lazywizard.console.Console;

import landlordsector.*;
import landlordsector.data.*;

/**
 * 2.7.0: lls_loyalty <company> <homes> sets how many homes a building company (or "local") has built for you, which
 * sets its loyalty level.
 */
public class LlsLoyalty implements BaseCommand {
    @Override
    public CommandResult runCommand(String args, CommandContext context) {
        if (!context.isInCampaign()) return CommandResult.WRONG_CONTEXT;
        String[] w = Lls.words(args);
        if (w.length < 2) return CommandResult.BAD_SYNTAX;
        List<String> ids = new ArrayList<>();
        ids.add(BuilderDefs.LOCAL);
        for (BuilderDefs.Def d : BuilderDefs.all()) ids.add(d.id);
        BuilderDefs.Def d = BuilderDefs.get(w[0]);
        if (d == null) {
            List<String> close = Lls.like(w[0], ids);
            Console.showMessage("No building company \"" + w[0] + "\"." + (close.isEmpty() ? "" : " Did you mean: "
                    + String.join(", ", close) + "?") + " lls_company lists them all.");
            return CommandResult.ERROR;
        }
        Integer n = Lls.number(w[1], 0, 9999, "The number of homes");
        if (n == null) return CommandResult.ERROR;
        Portfolio.get().construction().companyHomes().put(d.id, n);
        Console.showMessage(d.name + ": " + Builds.loyaltyLine(d.id));
        return CommandResult.SUCCESS;
    }
}
