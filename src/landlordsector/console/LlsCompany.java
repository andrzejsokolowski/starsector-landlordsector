package landlordsector.console;

import java.util.ArrayList;
import java.util.List;

import org.lazywizard.console.BaseCommand;
import org.lazywizard.console.Console;

import landlordsector.*;
import landlordsector.data.*;

/**
 * 2.7.0: lls_company [company|all] hires a building company (or every one in this game) for free, without visiting
 * its world. With nothing named it lists the companies and their ids.
 */
public class LlsCompany implements BaseCommand {
    @Override
    public CommandResult runCommand(String args, CommandContext context) {
        if (!context.isInCampaign()) return CommandResult.WRONG_CONTEXT;
        String[] w = Lls.words(args);
        List<String> ids = new ArrayList<>();
        for (BuilderDefs.Def d : BuilderDefs.all()) ids.add(d.id);
        if (w.length == 0) {
            StringBuilder sb = new StringBuilder("Building companies (lls_company <id> or all):");
            for (BuilderDefs.Def d : BuilderDefs.all()) {
                sb.append("\n  ").append(d.id).append(": ").append(d.name).append(", ").append(Builders.where(d));
            }
            Console.showMessage(sb.toString());
            return CommandResult.SUCCESS;
        }
        if ("all".equalsIgnoreCase(w[0])) {
            List<String> hired = new ArrayList<>();
            for (BuilderDefs.Def d : BuilderDefs.all()) {
                if (Builders.isHired(d.id) || Builders.homeMarket(d) == null) continue;
                if (Builders.hireFree(d) == null) hired.add(d.name);
            }
            Console.showMessage(hired.isEmpty() ? "Every building company in this game already works for you."
                    : "Hired for free: " + String.join(", ", hired) + ".");
            return CommandResult.SUCCESS;
        }
        BuilderDefs.Def d = BuilderDefs.get(w[0]);
        if (d == null || d.isLocal()) {
            List<String> close = Lls.like(w[0], ids);
            Console.showMessage("No building company \"" + w[0] + "\"." + (close.isEmpty() ? "" : " Did you mean: "
                    + String.join(", ", close) + "?") + " lls_company lists them all.");
            return CommandResult.ERROR;
        }
        String no = Builders.hireFree(d);
        Console.showMessage(no != null ? no : d.name + " works for you now, for free. Pick them on the Build tab.");
        return no != null ? CommandResult.ERROR : CommandResult.SUCCESS;
    }
}
