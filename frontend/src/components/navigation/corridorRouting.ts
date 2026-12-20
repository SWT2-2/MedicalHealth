import { floorElevation, type NavNode } from "./pumchModel";

export interface RouteWaypoint {
  x: number;
  y: number;
  z: number;
  floor: number;
}

export interface RoomDoorAnchor {
  hallX: number;
  hallZ: number;
  insideX: number;
  insideZ: number;
}

export function isWalledRoomNode(n: NavNode): boolean {
  if (n.category === "VERTICAL" || n.category === "ENTRANCE" || n.category === "CORRIDOR") {
    return false;
  }
  if (n.category === "AMENITY" && n.amenityKind !== "RESTROOM") {
    return false;
  }
  return true;
}

export function isElevatorNode(n: NavNode): boolean {
  return n.category === "VERTICAL" && (n.id.includes("_elev_e") || n.id.includes("_elev_w"));
}

/**
 * Returns the lobby point directly in front of the brushed-steel elevator doors
 * (East elevator doors face West at x=12.85 -> lobby x=11.6; West elevator doors face East at x=-12.85 -> lobby x=-11.6).
 */
export function getElevatorLobbyPoint(n: NavNode): { x: number; z: number } {
  const isEast = n.id.includes("_elev_e");
  return { x: isEast ? 11.6 : -11.6, z: n.z };
}

export function getRoomDoorAnchor(n: NavNode): RoomDoorAnchor {
  const bw = Math.max(4.4, (n.w ?? 10) - 1.0);
  const bd = Math.max(4.4, (n.d ?? 8) - 1.0);

  if (n.wing === "EMERGENCY_NORTH") {
    const doorZ = n.z + bd / 2;
    return {
      hallX: n.x,
      hallZ: doorZ + 1.45,
      insideX: n.x,
      insideZ: doorZ - 0.95
    };
  }

  const doorOnWest = n.x > 0;
  const doorX = doorOnWest ? n.x - bw / 2 : n.x + bw / 2;
  // Keep hallway point cleanly inside the unobstructed ±18.3m wing corridor away from elevator shafts (±17.15m)
  const rawHallX = doorOnWest ? doorX - 1.25 : doorX + 1.25;
  const hallX =
    n.wing === "OUTPATIENT_EAST"
      ? Math.max(18.2, Math.min(rawHallX, 18.8))
      : n.wing === "SURGICAL_WEST"
        ? Math.min(-18.2, Math.max(rawHallX, -18.8))
        : rawHallX;
  return {
    hallX,
    hallZ: n.z,
    insideX: doorOnWest ? doorX + 0.95 : doorX - 0.95,
    insideZ: n.z
  };
}

/**
 * Expands raw topological NavNode sequences into wall-free, shaft-free, doorway-aligned
 * corridor waypoints with smooth corner chamfering so arrows, auto-walk,
 * and admin 3D highlighted routes never clip through partition walls, columns, or elevator shafts.
 */
export function buildCorridorWaypoints(nodes: NavNode[], ex = 1.0): RouteWaypoint[] {
  if (nodes.length === 0) return [];
  const raw: RouteWaypoint[] = [];

  const pushPt = (x: number, z: number, floor: number) => {
    const y = floorElevation(floor, ex);
    const prev = raw[raw.length - 1];
    if (prev && prev.floor === floor && Math.hypot(prev.x - x, prev.z - z) < 0.3) {
      return;
    }
    raw.push({ x, y, z, floor });
  };

  for (let i = 0; i < nodes.length; i++) {
    const curr = nodes[i];
    const next = nodes[i + 1];

    if (i === 0) {
      if (isWalledRoomNode(curr)) {
        const d = getRoomDoorAnchor(curr);
        pushPt(d.insideX, d.insideZ, curr.floor);
        pushPt(d.hallX, d.hallZ, curr.floor);
      } else if (isElevatorNode(curr)) {
        const lp = getElevatorLobbyPoint(curr);
        pushPt(lp.x, lp.z, curr.floor);
      } else {
        pushPt(curr.x, curr.z, curr.floor);
      }
    }

    if (!next) break;

    // Vertical shaft transition (elevator or escalator)
    if (curr.floor !== next.floor) {
      if (isElevatorNode(curr)) {
        const prevNode = nodes[i - 1];
        const followingNode = nodes[i + 2];
        const continuingShaft =
          Boolean(prevNode) &&
          isElevatorNode(prevNode) &&
          prevNode.floor !== curr.floor;
        const leavingShaft =
          !followingNode ||
          !isElevatorNode(followingNode) ||
          followingNode.floor === next.floor;
        // Only push the lobby door points when entering / leaving the shaft so
        // multi-floor elevator rides do not spike through intermediate doors.
        if (!continuingShaft) {
          const lpFrom = getElevatorLobbyPoint(curr);
          pushPt(lpFrom.x, lpFrom.z, curr.floor);
        }
        pushPt(curr.x, curr.z, curr.floor);
        pushPt(next.x, next.z, next.floor);
        if (leavingShaft) {
          const lpTo = getElevatorLobbyPoint(next);
          pushPt(lpTo.x, lpTo.z, next.floor);
        }
      } else {
        pushPt(curr.x, curr.z, curr.floor);
        pushPt(next.x, next.z, next.floor);
      }
      continue;
    }

    const fl = curr.floor;
    const startPt = isWalledRoomNode(curr)
      ? (() => {
          const d = getRoomDoorAnchor(curr);
          return { x: d.hallX, z: d.hallZ };
        })()
      : isElevatorNode(curr)
        ? getElevatorLobbyPoint(curr)
        : { x: curr.x, z: curr.z };

    const endDoor = isWalledRoomNode(next) ? getRoomDoorAnchor(next) : null;
    const endPt = endDoor
      ? { x: endDoor.hallX, z: endDoor.hallZ }
      : isElevatorNode(next)
        ? getElevatorLobbyPoint(next)
        : { x: next.x, z: next.z };

    if (isWalledRoomNode(curr) || isElevatorNode(curr)) {
      pushPt(startPt.x, startPt.z, fl);
    }

    // Special case: 1F East Main Entrance (36, 17) skirts south of f1_register wall (z=16.5) before entering East corridor
    const isEastEntranceStart = curr.id === "f1_entrance" && endPt.x < 30;
    const isEastEntranceEnd = next.id === "f1_entrance" && startPt.x < 30;
    // Wall-free east entrance forecourt (entrance + wheelchair amenity): direct link.
    const isEastExteriorZone = (pt: { x: number; z: number }) => pt.x > 30 && pt.z > 16.8;
    const bothInEastExteriorZone = isEastExteriorZone(startPt) && isEastExteriorZone(endPt);

    if (bothInEastExteriorZone) {
      // Both points sit outside the east wall — no corridor detour needed.
    } else if (isEastEntranceStart) {
      pushPt(36, 18.2, fl);
      pushPt(18.3, 18.2, fl);
      if (endPt.x < 14) {
        // Need to cross to Atrium or East Elevator lobby (x=11.6) via z=7.5 (south of East shaft z=6.15)
        pushPt(18.3, 7.5, fl);
        pushPt(endPt.x, 7.5, fl);
      } else if (Math.abs(endPt.z - 18.2) > 0.6) {
        pushPt(18.3, endPt.z, fl);
      }
    } else if (isEastEntranceEnd) {
      if (startPt.x < 14) {
        pushPt(startPt.x, 7.5, fl);
        pushPt(18.3, 7.5, fl);
      } else {
        pushPt(18.3, startPt.z, fl);
      }
      pushPt(18.3, 18.2, fl);
      pushPt(36, 18.2, fl);
    } else {
      const startInEastCorridor = startPt.x >= 17.5;
      const endInEastCorridor = endPt.x >= 17.5;
      const startInWestCorridor = startPt.x <= -17.5;
      const endInWestCorridor = endPt.x <= -17.5;

      // Helper to bypass elevator shafts (x ∈ [±12.85, ±17.15], z ∈ [1.85, 6.15]) via north (z=0.6) or south (z=7.4) passage
      const bypassShaftZ = (zA: number, zB: number) => (zA + zB >= 8 ? 7.4 : 0.6);

      if (startInEastCorridor && endInEastCorridor) {
        // Walk cleanly along East wing corridor (x = 18.3)
        if (Math.abs(startPt.z - endPt.z) > 0.6) {
          pushPt(18.3, startPt.z, fl);
          pushPt(18.3, endPt.z, fl);
        }
      } else if (startInWestCorridor && endInWestCorridor) {
        // Walk cleanly along West wing corridor (x = -18.3)
        if (Math.abs(startPt.z - endPt.z) > 0.6) {
          pushPt(-18.3, startPt.z, fl);
          pushPt(-18.3, endPt.z, fl);
        }
      } else if (startInEastCorridor && !endInEastCorridor) {
        // Exit East wing corridor around East shaft to lobby/atrium/west wing
        const passZ = bypassShaftZ(startPt.z, endPt.z);
        pushPt(18.3, startPt.z, fl);
        pushPt(18.3, passZ, fl);
        if (endInWestCorridor) {
          pushPt(-18.3, passZ, fl);
          pushPt(-18.3, endPt.z, fl);
        } else {
          pushPt(11.6, passZ, fl);
          if (endPt.x < 8.5) {
            pushPt(11.6, 4.0, fl);
            pushPt(endPt.x, 4.0, fl);
          } else {
            pushPt(endPt.x, endPt.z, fl);
          }
        }
      } else if (!startInEastCorridor && endInEastCorridor) {
        // Enter East wing corridor from lobby/atrium/west wing around East shaft
        const passZ = bypassShaftZ(startPt.z, endPt.z);
        if (startInWestCorridor) {
          pushPt(-18.3, startPt.z, fl);
          pushPt(-18.3, passZ, fl);
          pushPt(18.3, passZ, fl);
          pushPt(18.3, endPt.z, fl);
        } else {
          if (startPt.x < 8.5) {
            pushPt(startPt.x, 4.0, fl);
            pushPt(11.6, 4.0, fl);
          }
          pushPt(11.6, passZ, fl);
          pushPt(18.3, passZ, fl);
          pushPt(18.3, endPt.z, fl);
        }
      } else if (startInWestCorridor && !endInWestCorridor) {
        // Exit West wing corridor around West shaft to lobby/atrium
        const passZ = bypassShaftZ(startPt.z, endPt.z);
        pushPt(-18.3, startPt.z, fl);
        pushPt(-18.3, passZ, fl);
        pushPt(-11.6, passZ, fl);
        if (endPt.x > -8.5) {
          pushPt(-11.6, 4.0, fl);
          pushPt(endPt.x, 4.0, fl);
        } else {
          pushPt(endPt.x, endPt.z, fl);
        }
      } else if (!startInWestCorridor && endInWestCorridor) {
        // Enter West wing corridor from lobby/atrium around West shaft
        const passZ = bypassShaftZ(startPt.z, endPt.z);
        if (startPt.x > -8.5) {
          pushPt(startPt.x, 4.0, fl);
          pushPt(-11.6, 4.0, fl);
        }
        pushPt(-11.6, passZ, fl);
        pushPt(-18.3, passZ, fl);
        pushPt(-18.3, endPt.z, fl);
      } else {
        // Both points are in the central atrium or elevator lobbies (|x| <= 13.5)
        const spineZ = 4.0;
        // Non-walled amenities such as f1_printer (13, 13.5) sit inside the
        // east shaft's X band. Pull them out to the safe lobby line x = ±11.6
        // before any Z traversal so routes never cut through the shaft.
        const safeLobbyX = (x: number) => (x < 0 ? -11.6 : 11.6);
        const startNeedsShaftBypass = Math.abs(startPt.x) > 12.2;
        const endNeedsShaftBypass = Math.abs(endPt.x) > 12.2;
        const safeStart = startNeedsShaftBypass
          ? { x: safeLobbyX(startPt.x), z: startPt.z }
          : startPt;
        const safeEnd = endNeedsShaftBypass ? { x: safeLobbyX(endPt.x), z: endPt.z } : endPt;
        if (startNeedsShaftBypass) {
          pushPt(safeStart.x, safeStart.z, fl);
        }
        const crossesColumns =
          (safeStart.x > 8.5 && safeEnd.x < 8.5) ||
          (safeStart.x < -8.5 && safeEnd.x > -8.5) ||
          Math.abs(safeStart.x - safeEnd.x) > 10;
        if (crossesColumns) {
          if (Math.abs(safeStart.z - spineZ) > 0.6) {
            pushPt(safeStart.x, spineZ, fl);
          }
          if (Math.abs(safeEnd.z - spineZ) > 0.6) {
            pushPt(safeEnd.x, spineZ, fl);
          }
        } else if (Math.abs(safeStart.x - safeEnd.x) > 0.6 && Math.abs(safeStart.z - safeEnd.z) > 0.6) {
          pushPt(safeStart.x, safeEnd.z, fl);
        }
        if (endNeedsShaftBypass) {
          pushPt(safeEnd.x, safeEnd.z, fl);
        }
      }
    }

    pushPt(endPt.x, endPt.z, fl);

    if (endDoor && (i === nodes.length - 2 || next.floor !== nodes[i + 2]?.floor)) {
      pushPt(endDoor.insideX, endDoor.insideZ, fl);
    }
  }

  // Smoothly chamfer sharp horizontal 90-degree corners for sleek, natural wayfinding lines
  if (raw.length < 3) return raw;
  const smoothed: RouteWaypoint[] = [raw[0]];
  for (let i = 1; i < raw.length - 1; i++) {
    const prev = raw[i - 1];
    const curr = raw[i];
    const next = raw[i + 1];
    const horizontalCorner = prev.floor === curr.floor && curr.floor === next.floor;
    if (!horizontalCorner) {
      smoothed.push(curr);
      continue;
    }
    const v1x = prev.x - curr.x;
    const v1z = prev.z - curr.z;
    const v2x = next.x - curr.x;
    const v2z = next.z - curr.z;
    const len1 = Math.hypot(v1x, v1z);
    const len2 = Math.hypot(v2x, v2z);
    if (len1 < 1.2 || len2 < 1.2) {
      smoothed.push(curr);
      continue;
    }
    const dot = (v1x * v2x + v1z * v2z) / (len1 * len2);
    if (Math.abs(dot) > 0.92) {
      smoothed.push(curr);
      continue;
    }
    const r = Math.min(0.65, len1 * 0.22, len2 * 0.22);
    smoothed.push({
      x: curr.x + (v1x / len1) * r,
      y: curr.y,
      z: curr.z + (v1z / len1) * r,
      floor: curr.floor
    });
    smoothed.push({
      x: curr.x + (v2x / len2) * r,
      y: curr.y,
      z: curr.z + (v2z / len2) * r,
      floor: curr.floor
    });
  }
  smoothed.push(raw[raw.length - 1]);
  return smoothed;
}
