package com.fs.starfarer.api.impl.campaign.rulecmd;

import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.util.Misc.Token;

import landlordsector.Actions;
import landlordsector.Builders;
import landlordsector.data.BuilderDefs;

/**
 * 2.0.0: adds "Hire" to a building company's conversation, greyed out when the player cannot pay. 2.5.0: with another
 * mod's person who can lend a company (Sephira Conclave's Berrec Lamarre), adds "Ask about a construction company",
 * greyed out until the relationship is high enough.
 */
public class LLS_BuilderOptions extends BaseCommandPlugin {

    public static final String OPTION = "lls_hire_builder";
    public static final String ASK = "lls_ask_builder";

    @Override
    public boolean doesCommandAddOptions() {
        return true;
    }

    @Override
    public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Token> params,
            Map<String, MemoryAPI> memoryMap) {
        BuilderDefs.Def via = viaCompany(dialog);
        if (via != null) {
            if (Builders.isHired(via.id)) return false;
            dialog.getOptionPanel().addOption("Ask about a construction company", ASK);
            String no = Builders.cannotHireVia(via, person(dialog));
            if (no != null && !no.equals("Not enough credits.")) {
                dialog.getOptionPanel().setEnabled(ASK, false);
                dialog.getOptionPanel().setTooltip(ASK, no);
            }
            return true;
        }
        Builders.State s = stateOf(dialog);
        if (s == null || s.hired) return false;
        BuilderDefs.Def d = s.def();
        if (d == null) return false;
        dialog.getOptionPanel().addOption("Hire " + d.name + " for " + Misc.getDGSCredits(d.hire), OPTION);
        dialog.getOptionPanel().setTooltip(OPTION, d.perk);
        if (Actions.credits() < d.hire) {
            dialog.getOptionPanel().setEnabled(OPTION, false);
            dialog.getOptionPanel().setTooltip(OPTION, d.perk + " Not enough credits.");
        }
        return true;
    }

    /** The person the player is talking to, or null. */
    public static PersonAPI person(InteractionDialogAPI dialog) {
        if (dialog == null || dialog.getInteractionTarget() == null) return null;
        return dialog.getInteractionTarget().getActivePerson();
    }

    /** The building company the player is talking to, or null. */
    public static Builders.State stateOf(InteractionDialogAPI dialog) {
        PersonAPI p = person(dialog);
        if (p == null) return null;
        Object id = p.getMemoryWithoutUpdate().get(Builders.FLAG);
        return id == null ? null : Builders.byFlag(String.valueOf(id));
    }

    /** 2.5.0: the company this person can lend you (Berrec: the Sephiran builders), or null. */
    public static BuilderDefs.Def viaCompany(InteractionDialogAPI dialog) {
        PersonAPI p = person(dialog);
        return p == null ? null : BuilderDefs.byVia(p.getId());
    }
}
