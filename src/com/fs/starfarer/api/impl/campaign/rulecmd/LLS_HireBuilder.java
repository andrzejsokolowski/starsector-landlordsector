package com.fs.starfarer.api.impl.campaign.rulecmd;

import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.util.Misc.Token;

import landlordsector.Actions;
import landlordsector.Builders;
import landlordsector.data.BuilderDefs;

/**
 * 2.0.0: hires the building company the player is talking to. 2.5.0: "LLS_HireBuilder ask" is the answer to "Ask about
 * a construction company" (Sephira Conclave's Berrec Lamarre), with the hire and back options; the hire then goes
 * through the company's person.
 */
public class LLS_HireBuilder extends BaseCommandPlugin {

    public static final String BACK = "lls_builder_back";

    @Override
    public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Token> params,
            Map<String, MemoryAPI> memoryMap) {
        BuilderDefs.Def via = LLS_BuilderOptions.viaCompany(dialog);
        if (via != null) return viaCompany(dialog, params, via);
        Builders.State s = LLS_BuilderOptions.stateOf(dialog);
        if (s == null) return false;
        BuilderDefs.Def d = s.def();
        String no = Builders.hire(s);
        if (no != null) {
            dialog.getTextPanel().addPara(no);
            return false;
        }
        hired(dialog, d);
        return true;
    }

    private boolean viaCompany(InteractionDialogAPI dialog, List<Token> params, BuilderDefs.Def d) {
        PersonAPI p = LLS_BuilderOptions.person(dialog);
        boolean ask = params != null && !params.isEmpty() && "ask".equals(params.get(0).getString(null));
        if (ask) {
            // A speaking character roleplays (the author's text rule); the numbers are in the option and its tooltip.
            dialog.getTextPanel().addPara("\"A construction company? You are asking the right man. The Conclave raised"
                    + " this Starkeep with its own hands, and the corps that did it answers to me. They do not cut"
                    + " corners, they do not run late, and they do not come cheap. For you, I can spare a crew.\"");
            dialog.getOptionPanel().clearOptions();
            String label = "Hire " + d.name + " for " + Misc.getDGSCredits(d.hire);
            dialog.getOptionPanel().addOption(label, LLS_BuilderOptions.OPTION);
            dialog.getOptionPanel().setTooltip(LLS_BuilderOptions.OPTION, d.perk);
            if (Actions.credits() < d.hire) {
                dialog.getOptionPanel().setEnabled(LLS_BuilderOptions.OPTION, false);
                dialog.getOptionPanel().setTooltip(LLS_BuilderOptions.OPTION, d.perk + " Not enough credits.");
            }
            dialog.getOptionPanel().addOption("Maybe later", BACK);
            return true;
        }
        String no = Builders.hireVia(d, p);
        if (no != null) {
            dialog.getTextPanel().addPara(no);
            return false;
        }
        hired(dialog, d);
        return true;
    }

    private void hired(InteractionDialogAPI dialog, BuilderDefs.Def d) {
        Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        dialog.getTextPanel().addPara("You paid " + Misc.getDGSCredits(d.hire) + ". " + d.name
                + " works for you now. Pick them for a home or an area upgrade on the Landlordsector tab of the Manage screen.",
                Misc.getTextColor(), Misc.getHighlightColor(), Misc.getDGSCredits(d.hire));
    }
}
