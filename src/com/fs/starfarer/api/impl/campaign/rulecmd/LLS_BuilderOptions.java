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

/** 2.0.0: adds "Hire" to a building company's conversation, greyed out when the player cannot pay. */
public class LLS_BuilderOptions extends BaseCommandPlugin {

    public static final String OPTION = "lls_hire_builder";

    @Override
    public boolean doesCommandAddOptions() {
        return true;
    }

    @Override
    public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Token> params,
            Map<String, MemoryAPI> memoryMap) {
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

    /** The building company the player is talking to, or null. */
    public static Builders.State stateOf(InteractionDialogAPI dialog) {
        if (dialog == null || dialog.getInteractionTarget() == null) return null;
        PersonAPI p = dialog.getInteractionTarget().getActivePerson();
        if (p == null) return null;
        Object id = p.getMemoryWithoutUpdate().get(Builders.FLAG);
        return id == null ? null : Builders.byFlag(String.valueOf(id));
    }
}
