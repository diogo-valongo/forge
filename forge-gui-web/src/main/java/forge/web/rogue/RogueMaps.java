package forge.web.rogue;

import forge.gamemodes.rogue.CodexHelper;
import forge.gamemodes.rogue.RoguePlanebound;
import forge.gamemodes.rogue.RogueRun;
import forge.gamemodes.rogue.flow.RogueFlow;
import forge.gamemodes.rogue.path.NodePlanebound;
import forge.gamemodes.rogue.path.RoguePath;
import forge.gamemodes.rogue.path.RoguePathNode;
import forge.item.PaperCard;
import forge.web.protocol.ToBrowser.RogueMapView;
import forge.web.protocol.ToBrowser.RogueNode;

import java.util.ArrayList;
import java.util.List;

/** The run's path as the page draws it (Forja-Mágica): what desktop's map shows of each node, and what the buttons under it do. */
final class RogueMaps {
    private RogueMaps() {
    }

    static RogueMapView map(final RogueFlow flow, final RogueRun run) {
        final RoguePath path = run.getPath();
        final RoguePathNode current = run.getCurrentNode();
        final int row = current == null ? -1 : current.getRowIndex();
        final List<Integer> reachable = current == null ? List.of() : path.getVisibleNodesInCurrentRow(row, flow.pathContext());
        final boolean choice = current != null && path.getNodesInRow(row).size() > 1;
        final boolean hidePlanes = flow.pathContext().hidePlanes;
        final List<RogueNode> nodes = new ArrayList<>();
        for (int i = 0; i < path.getNodeCount(); i++) {
            final RoguePathNode node = path.getNode(i);
            final boolean here = node == current;
            final boolean open = !here && choice && node.getRowIndex() == row && reachable.contains(i);
            if (node instanceof NodePlanebound plane) {
                final RoguePlanebound foe = plane.getRoguePlanebound();
                final boolean hidden = !plane.isRevealed() && (hidePlanes || path.isFaceDown(run, node));
                final PaperCard card = hidden || foe.planeName() == null ? null : CodexHelper.getPlaneCard(foe);
                nodes.add(new RogueNode(i, node.getRowIndex(), node.getColumnIndex(), plane.getPlaneboundType().name(), node.isCompleted(), here, open,
                        hidden, hidden ? null : foe.planeName(), hidden ? null : foe.planeboundName(), card == null ? null : card.getImageKey(false),
                        hidden ? 0 : plane.getPlaneboundLife(path.countPlaneboundRowsUpTo(node.getRowIndex())), plane.getGoldReward(),
                        plane.getWrathfulCount(), plane.getCursedCount()));
            } else {
                nodes.add(new RogueNode(i, node.getRowIndex(), node.getColumnIndex(), node.getType().name(), node.isCompleted(), here, open, false,
                        null, null, null, 0, 0, 0, 0));
            }
        }
        final RogueFlow.Reroll reroll = flow.reroll();
        return new RogueMapView(nodes, path.getMaxRow() + 1, current == null ? "" : flow.enterText(), reroll.left(), reroll.enabled(),
                reroll.left() > 0 ? reroll.reason() : null);
    }
}
