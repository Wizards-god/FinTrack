// The money-flow diagram: where money came from (left), one bar for "your money" in the middle,
// and where it went (right). Ribbon thickness is proportional to the dollars.

import { escapeHtml } from '../../core/dom.js';
import { formatCompactMoney, formatMoney } from '../../core/format.js';
import { followPointer, mountChart } from './chart-frame.js';

const NODE_WIDTH = 10;
const NODE_GAP = 10;

/** A ribbon between two vertical edges, curving smoothly from (fromX, fromY) to (toX, toY). */
function ribbon(fromX, fromY, toX, toY, thickness, color, opacity, nodeId) {
  if (thickness < 0.3) return '';
  const middleX = (fromX + toX) / 2;
  const shape = `M${fromX},${fromY} C${middleX},${fromY} ${middleX},${toY} ${toX},${toY} `
    + `L${toX},${toY + thickness} C${middleX},${toY + thickness} ${middleX},${fromY + thickness} ${fromX},${fromY + thickness} Z`;
  return `<path data-ribbon="${nodeId}" data-resting-opacity="${opacity}" d="${shape}" fill="${color}" fill-opacity="${opacity}"/>`;
}

/**
 * Nudges label positions apart so no two are closer than `minimumGap` px, and keeps the last one
 * inside the chart. Returns the y for each label (each starts at the middle of its node).
 */
function spreadLabels(nodes, minimumGap, lowestAllowedY) {
  const labelYs = nodes.map((node) => node.y + node.height / 2);
  for (let index = 1; index < labelYs.length; index++) {
    if (labelYs[index] - labelYs[index - 1] < minimumGap) labelYs[index] = labelYs[index - 1] + minimumGap;
  }

  const overflow = labelYs.length ? labelYs[labelYs.length - 1] - lowestAllowedY : 0;
  if (overflow > 0) {
    // Pushed off the bottom: pull the last label up, then push the others up after it.
    labelYs[labelYs.length - 1] -= overflow;
    for (let index = labelYs.length - 2; index >= 0; index--) {
      if (labelYs[index + 1] - labelYs[index] < minimumGap) labelYs[index] = labelYs[index + 1] - minimumGap;
    }
  }
  return labelYs;
}

/**
 * The diagonal stripes drawn on a hatched node (One-time), so it reads as apart from the regular groups.
 * The stripes take the node's own color; the id is used as fill="url(#…)".
 */
const hatchPattern = (color) => `<defs><pattern id="sankey-hatch" width="6" height="6" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">`
  + `<rect width="6" height="6" fill="${color}" fill-opacity="0.25"/><rect width="3" height="6" fill="${color}"/></pattern></defs>`;

/** sources / uses: [{ label, value, color?, muted?, hatched? }] from finance/flow.js. total: the larger side's sum. */
export function drawSankey(container, { sources, uses, total }) {
  const rowCount = Math.max(sources.length, uses.length);
  const height = Math.max(240, 48 + rowCount * 46);
  let nodePositions = []; // where each side node landed, for hover hit-testing

  const chart = mountChart(container, height, (width) => {
    const isNarrow = width < 560; // phones: labels go inside the chart instead of beside it
    const labelSpace = isNarrow ? 0 : Math.min(170, width * 0.22);
    const leftX = labelSpace;
    const centerX = width / 2 - NODE_WIDTH / 2;
    const rightX = width - labelSpace - NODE_WIDTH;
    const top = 10;
    const innerHeight = height - 20;

    // Pixels per dollar: as big as possible while both sides, gaps included, still fit.
    const scaleToFit = (nodeCount) => (innerHeight - NODE_GAP * Math.max(nodeCount - 1, 0)) / Math.max(total, 0.01);
    const pixelsPerDollar = Math.min(scaleToFit(sources.length), scaleToFit(uses.length));

    /** Stacks nodes top to bottom with gaps between them, centered vertically. */
    const stackNodes = (items) => {
      const usedHeight = items.reduce((sum, item) => sum + item.value * pixelsPerDollar, 0) + NODE_GAP * Math.max(items.length - 1, 0);
      let y = top + (innerHeight - usedHeight) / 2;
      return items.map((item) => {
        const nodeHeight = Math.max(item.value * pixelsPerDollar, 1.5); // tiny amounts stay visible
        const node = { ...item, y, height: nodeHeight };
        y += nodeHeight + NODE_GAP;
        return node;
      });
    };

    const leftNodes = stackNodes(sources);
    const rightNodes = stackNodes(uses);
    const centerHeight = total * pixelsPerDollar;
    const centerTop = top + (innerHeight - centerHeight) / 2;
    nodePositions = [];
    let svg = hatchPattern('var(--palette-0)');

    // Ribbons from each source into the middle bar, filling it from the top…
    let centerY = centerTop;
    leftNodes.forEach((node, index) => {
      const thickness = node.value * pixelsPerDollar;
      svg += ribbon(leftX + NODE_WIDTH, node.y, centerX, centerY, thickness, 'var(--muted)', node.muted ? 0.10 : 0.20, `L${index}`);
      centerY += thickness;
    });
    // …and out of it to each use, again from the top.
    centerY = centerTop;
    rightNodes.forEach((node, index) => {
      const thickness = node.value * pixelsPerDollar;
      svg += ribbon(centerX + NODE_WIDTH, centerY, rightX, node.y, thickness, node.color, node.muted ? 0.18 : 0.32, `R${index}`);
      centerY += thickness;
    });

    // The nodes themselves.
    leftNodes.forEach((node, index) => {
      svg += `<rect x="${leftX}" y="${node.y}" width="${NODE_WIDTH}" height="${node.height}" rx="2" fill="${node.muted ? 'var(--axis-line)' : 'var(--muted)'}"/>`;
      nodePositions.push({ id: `L${index}`, x: leftX, y: node.y, height: node.height, label: node.label, value: node.value, side: 'in' });
    });
    svg += `<rect x="${centerX}" y="${centerTop}" width="${NODE_WIDTH}" height="${centerHeight}" rx="2" fill="var(--text)" opacity="0.85"/>`;
    rightNodes.forEach((node, index) => {
      svg += `<rect x="${rightX}" y="${node.y}" width="${NODE_WIDTH}" height="${node.height}" rx="2" fill="${node.hatched ? 'url(#sankey-hatch)' : node.color}"/>`;
      nodePositions.push({ id: `R${index}`, x: rightX, y: node.y, height: node.height, label: node.label, value: node.value, side: 'out' });
    });

    /** A node's name and amount. Wide screens put them outside the diagram, with a short leader line if nudged. */
    const nodeLabel = (node, side, labelY) => {
      const name = escapeHtml(node.label);
      const amount = formatCompactMoney(node.value);
      const isLeft = side === 'left';

      if (isNarrow) {
        const x = isLeft ? leftX + NODE_WIDTH + 6 : rightX - 6;
        return `<text class="chart-label" x="${x}" y="${labelY + 4}" text-anchor="${isLeft ? 'start' : 'end'}">${name} <tspan class="num chart-amount">${amount}</tspan></text>`;
      }

      const x = isLeft ? leftX - 10 : rightX + NODE_WIDTH + 10;
      const anchor = isLeft ? 'end' : 'start';
      const nodeMiddle = node.y + node.height / 2;
      const wasNudged = Math.abs(labelY - nodeMiddle) > 2;
      const nodeEdgeX = isLeft ? leftX : rightX + NODE_WIDTH;
      const leaderEndX = isLeft ? leftX - 6 : rightX + NODE_WIDTH + 6;
      const leader = wasNudged ? `<path d="M${nodeEdgeX},${nodeMiddle} L${leaderEndX},${labelY}" stroke="var(--axis-line)" fill="none"/>` : '';
      return `${leader}<text class="chart-label" x="${x}" y="${labelY - 2}" text-anchor="${anchor}">${name}</text>`
        + `<text class="chart-tick num" x="${x}" y="${labelY + 12}" text-anchor="${anchor}">${amount}</text>`;
    };

    const minimumLabelGap = isNarrow ? 16 : 30; // wide labels are two lines tall
    const lowestLabelY = top + innerHeight - 8;
    const leftLabelYs = spreadLabels(leftNodes, minimumLabelGap, lowestLabelY);
    const rightLabelYs = spreadLabels(rightNodes, minimumLabelGap, lowestLabelY);
    leftNodes.forEach((node, index) => { svg += nodeLabel(node, 'left', leftLabelYs[index]); });
    rightNodes.forEach((node, index) => { svg += nodeLabel(node, 'right', rightLabelYs[index]); });
    return svg;
  });

  const restoreRibbons = () => chart.svg()?.querySelectorAll('[data-ribbon]').forEach((path) => path.setAttribute('fill-opacity', path.dataset.restingOpacity));

  followPointer(container, chart, {
    onMove(pointerX, pointerY) {
      // A little forgiveness around each node so thin ones are still easy to hit.
      const node = nodePositions.find((candidate) => pointerX >= candidate.x - 8 && pointerX <= candidate.x + NODE_WIDTH + 8
        && pointerY >= candidate.y - 3 && pointerY <= candidate.y + candidate.height + 3);
      restoreRibbons();
      if (!node) {
        chart.hideTooltip();
        return;
      }

      // Fade every ribbon except the hovered node's.
      chart.svg().querySelectorAll('[data-ribbon]').forEach((path) => {
        if (path.dataset.ribbon !== node.id) path.setAttribute('fill-opacity', '0.06');
      });
      const share = total > 0 ? Math.round((node.value / total) * 100) : 0;
      chart.showTooltip(`<b>${escapeHtml(node.label)}</b><div class="row"><span>${node.side === 'in' ? 'Came in' : 'Went to'}</span><span class="num">${formatMoney(node.value)}</span></div><div class="row"><span>Share</span><span class="num">${share}%</span></div>`,
        node.x + NODE_WIDTH / 2, node.y + node.height / 2);
    },
    onLeave: restoreRibbons,
  });
}
