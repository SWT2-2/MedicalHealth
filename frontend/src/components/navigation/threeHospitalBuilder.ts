import * as THREE from "three";
import { FLOOR_DEFS, floorElevation, NAV_NODES, type NavNode } from "./pumchModel";

export interface WallCollider {
  floor: number;
  minX: number;
  maxX: number;
  minZ: number;
  maxZ: number;
}

export interface BuiltHospitalScene {
  root: THREE.Group;
  floorGroups: Map<number, THREE.Group>;
  roomMeshes: Map<string, THREE.Mesh>;
  roomEdgeLines: Map<string, THREE.LineSegments>;
  exteriorShellGroup: THREE.Group;
  colliders: WallCollider[];
  elevatorCars: Array<{
    mesh: THREE.Mesh;
    x: number;
    z: number;
    minY: number;
    maxY: number;
    speed: number;
    phase: number;
  }>;
  shaftMeshes: { east: THREE.Mesh; west: THREE.Mesh };
  updateExplode: (
    explode: number,
    focusedFloor: number | null,
    shellOpacity?: number,
    firstPersonMode?: boolean
  ) => void;
  dispose: () => void;
}

interface BoxTransform {
  x: number;
  y: number;
  z: number;
  sx: number;
  sy: number;
  sz: number;
}

export function createGlowTexture(
  innerColor = "#ffffff",
  outerColor = "rgba(56,189,248,0)"
): THREE.CanvasTexture {
  const size = 128;
  const canvas = document.createElement("canvas");
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext("2d")!;
  const grad = ctx.createRadialGradient(size / 2, size / 2, 2, size / 2, size / 2, size / 2);
  grad.addColorStop(0, innerColor);
  grad.addColorStop(0.28, innerColor);
  grad.addColorStop(0.6, outerColor.replace("0)", "0.45)"));
  grad.addColorStop(1, outerColor);
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, size, size);
  const tex = new THREE.CanvasTexture(canvas);
  tex.needsUpdate = true;
  return tex;
}

function createFloorTileTexture(isXray: boolean): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 512;
  canvas.height = 512;
  const ctx = canvas.getContext("2d")!;

  ctx.fillStyle = isXray ? "#f1f6fa" : "#f3f6f9";
  ctx.fillRect(0, 0, 512, 512);

  // Subtle polished hospital terrazzo stone variation
  for (let y = 0; y < 512; y += 64) {
    for (let x = 0; x < 512; x += 64) {
      const shade = ((x + y) / 64) % 2 === 0 ? "#f6f9fc" : "#edf3f8";
      ctx.fillStyle = shade;
      ctx.fillRect(x + 1, y + 1, 62, 62);
    }
  }
  ctx.fillStyle = "rgba(148,163,184,0.12)";
  for (let i = 0; i < 200; i++) {
    const rx = (i * 97) % 512;
    const ry = (i * 151) % 512;
    ctx.fillRect(rx, ry, 2, 2);
  }

  ctx.strokeStyle = isXray ? "rgba(31,122,168,0.14)" : "rgba(148,163,184,0.28)";
  ctx.lineWidth = 1.5;
  const step = 64;
  for (let i = 0; i <= 512; i += step) {
    ctx.beginPath();
    ctx.moveTo(i, 0);
    ctx.lineTo(i, 512);
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(0, i);
    ctx.lineTo(512, i);
    ctx.stroke();
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(9, 9);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createCeilingGridTexture(): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 256;
  const ctx = canvas.getContext("2d")!;
  ctx.fillStyle = "#f4f7fa";
  ctx.fillRect(0, 0, 256, 256);
  ctx.strokeStyle = "#cbd5e1";
  ctx.lineWidth = 2;
  for (let i = 0; i <= 256; i += 64) {
    ctx.beginPath();
    ctx.moveTo(i, 0);
    ctx.lineTo(i, 256);
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(0, i);
    ctx.lineTo(256, i);
    ctx.stroke();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(10, 14);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createQueueScreenTexture(roomShort: string, ticketNo: string): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 144;
  const ctx = canvas.getContext("2d")!;
  ctx.fillStyle = "#0b253c";
  ctx.fillRect(0, 0, 256, 144);
  ctx.fillStyle = "#1f7aa8";
  ctx.fillRect(0, 0, 256, 36);
  ctx.fillStyle = "#ffffff";
  ctx.font = "bold 19px 'Microsoft YaHei', sans-serif";
  ctx.textAlign = "center";
  ctx.fillText(roomShort, 128, 25);
  ctx.fillStyle = "#38bdf8";
  ctx.font = "bold 34px 'Segoe UI', sans-serif";
  ctx.fillText(ticketNo, 128, 86);
  ctx.fillStyle = "#94a3b8";
  ctx.font = "600 14px 'Microsoft YaHei', sans-serif";
  ctx.fillText("请按叫号有序进入就诊", 128, 122);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createElevatorDisplayTexture(floorStr: string, bankTitle: string): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 96;
  const ctx = canvas.getContext("2d")!;
  ctx.fillStyle = "#0b1929";
  ctx.fillRect(0, 0, 256, 96);
  ctx.strokeStyle = "#334155";
  ctx.lineWidth = 4;
  ctx.strokeRect(2, 2, 252, 92);

  // Top bank title bar
  ctx.fillStyle = "#1f7aa8";
  ctx.fillRect(4, 4, 248, 28);
  ctx.fillStyle = "#ffffff";
  ctx.font = "bold 15px 'Microsoft YaHei', sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillText(bankTitle, 128, 18);

  // LED Floor indicator + direction arrow
  ctx.fillStyle = "#38bdf8";
  ctx.font = "bold 36px 'Segoe UI', sans-serif";
  ctx.fillText(`▲ ${floorStr}`, 128, 64);

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createElevatorDoorTexture(): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 512;
  const ctx = canvas.getContext("2d")!;
  const grad = ctx.createLinearGradient(0, 0, 256, 0);
  grad.addColorStop(0, "#b8c4d0");
  grad.addColorStop(0.25, "#d8e1ea");
  grad.addColorStop(0.48, "#c2ceda");
  grad.addColorStop(0.5, "#334155");
  grad.addColorStop(0.52, "#c2ceda");
  grad.addColorStop(0.75, "#dfe7ef");
  grad.addColorStop(1, "#b4c1ce");
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 256, 512);

  // Subtle horizontal brushed-steel sheen lines
  ctx.fillStyle = "rgba(255,255,255,0.14)";
  for (let y = 0; y < 512; y += 6) {
    ctx.fillRect(0, y, 256, 1);
  }

  // Center door seam shadow
  ctx.fillStyle = "#1e293b";
  ctx.fillRect(126, 0, 4, 512);

  // Subtle stainless safety bumper band & narrow glass vision strips
  ctx.fillStyle = "rgba(15, 23, 42, 0.25)";
  ctx.fillRect(96, 90, 14, 240);
  ctx.fillRect(146, 90, 14, 240);
  ctx.fillStyle = "rgba(186, 230, 253, 0.45)";
  ctx.fillRect(98, 92, 10, 236);
  ctx.fillRect(148, 92, 10, 236);

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createElevatorCallPanelTexture(): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 64;
  canvas.height = 128;
  const ctx = canvas.getContext("2d")!;
  ctx.fillStyle = "#cbd5e1";
  ctx.fillRect(0, 0, 64, 128);
  ctx.strokeStyle = "#475569";
  ctx.lineWidth = 4;
  ctx.strokeRect(2, 2, 60, 124);

  // Up button circle + glowing triangle
  ctx.fillStyle = "#0f172a";
  ctx.beginPath();
  ctx.arc(32, 42, 16, 0, Math.PI * 2);
  ctx.fill();
  ctx.fillStyle = "#38bdf8";
  ctx.beginPath();
  ctx.moveTo(32, 32);
  ctx.lineTo(42, 48);
  ctx.lineTo(22, 48);
  ctx.closePath();
  ctx.fill();

  // Down button circle + glowing triangle
  ctx.fillStyle = "#0f172a";
  ctx.beginPath();
  ctx.arc(32, 86, 16, 0, Math.PI * 2);
  ctx.fill();
  ctx.fillStyle = "#f59e0b";
  ctx.beginPath();
  ctx.moveTo(32, 96);
  ctx.lineTo(42, 80);
  ctx.lineTo(22, 80);
  ctx.closePath();
  ctx.fill();

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createRoadTexture(_isXray: boolean): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 512;
  const ctx = canvas.getContext("2d")!;
  ctx.fillStyle = "#4b5563";
  ctx.fillRect(0, 0, 256, 512);

  // Side lane edges
  ctx.fillStyle = "#e2e8f0";
  ctx.fillRect(12, 0, 5, 512);
  ctx.fillRect(239, 0, 5, 512);

  // Double yellow center line
  ctx.fillStyle = "#facc15";
  ctx.fillRect(122, 0, 4, 512);
  ctx.fillRect(130, 0, 4, 512);

  // Dashed lane lines
  ctx.fillStyle = "rgba(248,250,252,0.85)";
  for (let y = 16; y < 512; y += 64) {
    ctx.fillRect(66, y, 4, 30);
    ctx.fillRect(186, y, 4, 30);
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(1, 5);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createSignCanvasTexture(
  title: string,
  subtitle: string,
  bgHex: string,
  borderHex: string,
  textHex = "#f8fafc"
): THREE.CanvasTexture {
  const canvas = document.createElement("canvas");
  canvas.width = 512;
  canvas.height = 128;
  const ctx = canvas.getContext("2d")!;

  ctx.fillStyle = bgHex;
  ctx.fillRect(0, 0, 512, 128);
  ctx.strokeStyle = borderHex;
  ctx.lineWidth = 6;
  ctx.strokeRect(4, 4, 504, 120);

  ctx.fillStyle = textHex;
  ctx.font = "bold 40px 'Microsoft YaHei', 'PingFang SC', sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillText(title, 256, subtitle ? 48 : 66);

  if (subtitle) {
    ctx.fillStyle = borderHex;
    ctx.font = "600 20px 'Segoe UI', 'Microsoft YaHei', sans-serif";
    ctx.fillText(subtitle, 256, 94);
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createRoomLabelSprite(text: string, subText?: string): THREE.Sprite {
  const canvas = document.createElement("canvas");
  canvas.width = 280;
  canvas.height = 76;
  const ctx = canvas.getContext("2d")!;

  ctx.fillStyle = "rgba(255, 255, 255, 0.94)";
  ctx.beginPath();
  ctx.roundRect(8, 8, 264, 60, 14);
  ctx.fill();
  ctx.strokeStyle = "rgba(14, 165, 233, 0.65)";
  ctx.lineWidth = 3;
  ctx.stroke();

  ctx.fillStyle = "#0f172a";
  ctx.font = "bold 23px 'Microsoft YaHei', 'PingFang SC', sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillText(text, 140, subText ? 29 : 38);

  if (subText) {
    ctx.fillStyle = "#0369a1";
    ctx.font = "600 15px 'Segoe UI', 'Microsoft YaHei', sans-serif";
    ctx.fillText(subText, 140, 52);
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  const mat = new THREE.SpriteMaterial({ map: tex, transparent: true, depthTest: false });
  const sprite = new THREE.Sprite(mat);
  sprite.scale.set(9.2, 2.5, 1);
  return sprite;
}

function createInstancedBoxes(
  transforms: BoxTransform[],
  material: THREE.Material,
  castShadow: boolean,
  receiveShadow: boolean
): THREE.InstancedMesh {
  const geo = new THREE.BoxGeometry(1, 1, 1);
  const mesh = new THREE.InstancedMesh(geo, material, Math.max(1, transforms.length));
  const dummy = new THREE.Object3D();
  for (let i = 0; i < transforms.length; i++) {
    const tr = transforms[i];
    dummy.position.set(tr.x, tr.y, tr.z);
    dummy.scale.set(tr.sx, tr.sy, tr.sz);
    dummy.rotation.set(0, 0, 0);
    dummy.updateMatrix();
    mesh.setMatrixAt(i, dummy.matrix);
  }
  mesh.instanceMatrix.needsUpdate = true;
  mesh.castShadow = castShadow;
  mesh.receiveShadow = receiveShadow;
  return mesh;
}

/**
 * Adds low-poly hospital interior furniture / medical devices inside key rooms
 * so floor cross-sections read immediately as a real clinical space.
 */
function populateRoomFurniture(
  fg: THREE.Group,
  node: NavNode,
  isXray: boolean
) {
  const woodMat = new THREE.MeshStandardMaterial({
    color: isXray ? 0xd8cbb8 : 0xd6c7b2,
    roughness: 0.6,
    transparent: true,
    opacity: isXray ? 0.55 : 0.95
  });
  const whiteMedMat = new THREE.MeshStandardMaterial({
    color: 0xf8fafc,
    roughness: 0.25,
    metalness: 0.12,
    transparent: true,
    opacity: isXray ? 0.65 : 0.98
  });
  const accentMat = new THREE.MeshStandardMaterial({
    color: 0x1f7aa8,
    emissive: 0x0e4f6d,
    emissiveIntensity: 0.15,
    roughness: 0.3,
    transparent: true,
    opacity: isXray ? 0.72 : 0.96
  });
  const cushionMat = new THREE.MeshStandardMaterial({
    color: isXray ? 0x60a5fa : 0x3b82f6,
    roughness: 0.7,
    transparent: true,
    opacity: isXray ? 0.52 : 0.92
  });

  const tagFurn = (m: THREE.Object3D, baseOp: number) => {
    m.userData = { isFurniture: true, baseOpacity: baseOp };
    fg.add(m);
  };

  if (node.id === "b1_radiology") {
    // Recognizable CT / MRI Torus Ring Scanner + Sliding Table
    const gantry = new THREE.Mesh(new THREE.TorusGeometry(1.75, 0.55, 14, 28), whiteMedMat);
    gantry.position.set(node.x - 2.2, 1.95, node.z - 1.2);
    gantry.rotation.y = Math.PI / 2;
    tagFurn(gantry, isXray ? 0.5 : 0.98);

    const gantryBase = new THREE.Mesh(new THREE.BoxGeometry(1.4, 0.85, 3.8), whiteMedMat);
    gantryBase.position.set(node.x - 2.2, 0.45, node.z - 1.2);
    tagFurn(gantryBase, isXray ? 0.45 : 0.96);

    const innerRing = new THREE.Mesh(new THREE.TorusGeometry(1.22, 0.12, 8, 24), accentMat);
    innerRing.position.set(node.x - 1.75, 1.95, node.z - 1.2);
    innerRing.rotation.y = Math.PI / 2;
    tagFurn(innerRing, isXray ? 0.65 : 0.95);

    const scanTable = new THREE.Mesh(new THREE.BoxGeometry(4.2, 0.28, 1.25), cushionMat);
    scanTable.position.set(node.x + 1.2, 1.15, node.z - 1.2);
    tagFurn(scanTable, isXray ? 0.4 : 0.92);

    const tablePedestal = new THREE.Mesh(new THREE.BoxGeometry(1.6, 1.0, 0.95), whiteMedMat);
    tablePedestal.position.set(node.x + 2.0, 0.52, node.z - 1.2);
    tagFurn(tablePedestal, isXray ? 0.4 : 0.95);

    // Second MRI unit in rear bay
    const mri = new THREE.Mesh(new THREE.TorusGeometry(1.55, 0.52, 12, 24), whiteMedMat);
    mri.position.set(node.x - 2.2, 1.8, node.z + 3.6);
    mri.rotation.y = Math.PI / 2;
    tagFurn(mri, isXray ? 0.48 : 0.96);
  } else if (node.id === "f1_register") {
    // 21-Window Main Service Counter + Self-Service Kiosk Array + Waiting Benches
    const counter = new THREE.Mesh(new THREE.BoxGeometry(11.8, 1.05, 1.3), woodMat);
    counter.position.set(node.x, 0.54, node.z - 2.6);
    tagFurn(counter, isXray ? 0.4 : 0.96);

    const counterTop = new THREE.Mesh(new THREE.BoxGeometry(12.0, 0.14, 1.5), whiteMedMat);
    counterTop.position.set(node.x, 1.12, node.z - 2.6);
    tagFurn(counterTop, isXray ? 0.45 : 0.98);

    // Row of 6 representative self-service kiosks (representing the 58-kiosk network)
    for (let k = -2.5; k <= 2.5; k += 1.0) {
      const kioskBody = new THREE.Mesh(new THREE.BoxGeometry(0.62, 1.55, 0.55), whiteMedMat);
      kioskBody.position.set(node.x + k * 1.9, 0.78, node.z + 2.4);
      tagFurn(kioskBody, isXray ? 0.42 : 0.96);

      const screen = new THREE.Mesh(new THREE.BoxGeometry(0.48, 0.52, 0.08), accentMat);
      screen.position.set(node.x + k * 1.9, 1.18, node.z + 2.7);
      tagFurn(screen, isXray ? 0.65 : 0.98);
    }

    // Circular Information / Triage Desk in Atrium near main lobby
    const infoDesk = new THREE.Mesh(new THREE.CylinderGeometry(2.1, 2.2, 1.05, 20), whiteMedMat);
    infoDesk.position.set(node.x - 10.5, 0.53, node.z + 2.0);
    tagFurn(infoDesk, isXray ? 0.4 : 0.96);
    const infoTrim = new THREE.Mesh(new THREE.CylinderGeometry(2.22, 2.22, 0.16, 20), accentMat);
    infoTrim.position.set(node.x - 10.5, 1.08, node.z + 2.0);
    tagFurn(infoTrim, isXray ? 0.55 : 0.96);
  } else if (node.id === "f1_pharmacy") {
    // Dispensing Counter + Medicine Shelving Racks
    const counter = new THREE.Mesh(new THREE.BoxGeometry(13.0, 1.05, 1.1), whiteMedMat);
    counter.position.set(node.x, 0.54, node.z - 2.8);
    tagFurn(counter, isXray ? 0.4 : 0.96);
    for (const rz of [0.2, 2.4]) {
      const shelf = new THREE.Mesh(new THREE.BoxGeometry(11.5, 2.0, 0.7), woodMat);
      shelf.position.set(node.x, 1.02, node.z + rz);
      tagFurn(shelf, isXray ? 0.35 : 0.92);
    }
  } else if (node.id === "f2_blood") {
    // Blood Draw Windows & Waiting Benches
    const drawDesk = new THREE.Mesh(new THREE.BoxGeometry(12.5, 0.95, 1.1), whiteMedMat);
    drawDesk.position.set(node.x, 0.48, node.z - 2.5);
    tagFurn(drawDesk, isXray ? 0.42 : 0.96);

    for (const bx of [-3.6, 0, 3.6]) {
      const bench = new THREE.Mesh(new THREE.BoxGeometry(2.8, 0.52, 0.85), cushionMat);
      bench.position.set(node.x + bx, 0.28, node.z + 2.2);
      tagFurn(bench, isXray ? 0.38 : 0.92);
    }
  } else if (
    node.category === "CLINIC" ||
    node.category === "EXAM" ||
    node.category === "SERVICE"
  ) {
    // Consultation desk + Examination bed + Waiting bench
    const desk = new THREE.Mesh(new THREE.BoxGeometry(2.4, 0.78, 1.1), woodMat);
    desk.position.set(node.x - 2.0, 0.4, node.z - 1.4);
    tagFurn(desk, isXray ? 0.35 : 0.94);

    const bed = new THREE.Mesh(new THREE.BoxGeometry(2.8, 0.65, 1.15), cushionMat);
    bed.position.set(node.x + 2.1, 0.36, node.z - 1.2);
    tagFurn(bed, isXray ? 0.38 : 0.94);

    const bench = new THREE.Mesh(new THREE.BoxGeometry(3.8, 0.48, 0.75), cushionMat);
    bench.position.set(node.x, 0.26, node.z + 2.2);
    tagFurn(bench, isXray ? 0.32 : 0.9);
  }
}

export function buildHospital3DModel(mode: "PATIENT" | "XRAY"): BuiltHospitalScene {
  const root = new THREE.Group();
  const floorGroups = new Map<number, THREE.Group>();
  const roomMeshes = new Map<string, THREE.Mesh>();
  const roomEdgeLines = new Map<string, THREE.LineSegments>();
  const exteriorShellGroup = new THREE.Group();
  const colliders: WallCollider[] = [];
  // Temporary BoxGeometry instances created only to derive EdgesGeometry outlines.
  const edgeSourceGeometries: THREE.BufferGeometry[] = [];
  const isXray = mode === "XRAY";

  const floorTileTex = createFloorTileTexture(isXray);
  const ceilingGridTex = isXray ? null : createCeilingGridTexture();
  const roadTex = createRoadTexture(isXray);

  const y1F = floorElevation(1, 1.0);
  const yB1 = floorElevation(-1, 1.0);
  const yTopEast = floorElevation(8, 1.0) + 4.4;
  const yTopWest = floorElevation(5, 1.0) + 4.2;
  const yTopEmerg = floorElevation(2, 1.0) + 4.2;

  // =========================================================================
  // 1. CAMPUS & URBAN CONTEXT (北京协和医院东单院区 · 帅府园一号)
  // =========================================================================
  const groundGroup = new THREE.Group();
  const groundY = y1F - 0.35;

  const sitePlane = new THREE.Mesh(
    new THREE.PlaneGeometry(260, 220),
    new THREE.MeshStandardMaterial({
      color: 0xdce6ee,
      roughness: 0.92,
      metalness: 0.02
    })
  );
  sitePlane.rotation.x = -Math.PI / 2;
  sitePlane.position.y = groundY - 0.16;
  sitePlane.receiveShadow = true;
  groundGroup.add(sitePlane);

  // Architectural limestone plaza apron around building + landscaped green lawn strips
  const plaza = new THREE.Mesh(
    new THREE.BoxGeometry(112, 0.24, 86),
    new THREE.MeshStandardMaterial({
      color: 0xedf2f7,
      roughness: 0.78,
      metalness: 0.04
    })
  );
  plaza.position.set(4, groundY - 0.08, 2);
  plaza.receiveShadow = true;
  groundGroup.add(plaza);

  const lawnMat = new THREE.MeshStandardMaterial({
    color: 0xbfd8c2,
    roughness: 0.88,
    metalness: 0.02
  });
  for (const [lx, lz, lw, ld] of [
    [54, -14, 7.5, 42],
    [2, 39, 84, 7.5],
    [-47, 2, 7.5, 58]
  ] as Array<[number, number, number, number]>) {
    const lawn = new THREE.Mesh(new THREE.BoxGeometry(lw, 0.14, ld), lawnMat);
    lawn.position.set(lx, groundY + 0.02, lz);
    lawn.receiveShadow = true;
    groundGroup.add(lawn);
  }

  if (isXray) {
    const grid = new THREE.GridHelper(240, 48, 0xb8cfdf, 0xd4e2ec);
    grid.position.y = groundY - 0.13;
    groundGroup.add(grid);
  }

  // East Road: 东单北大街
  const eastRoad = new THREE.Mesh(
    new THREE.BoxGeometry(16, 0.16, 165),
    new THREE.MeshStandardMaterial({ map: roadTex, roughness: 0.84 })
  );
  eastRoad.position.set(66, groundY - 0.04, 0);
  eastRoad.receiveShadow = true;
  groundGroup.add(eastRoad);

  // North Road: 煤渣胡同 (Emergency Access)
  const northRoadTex = roadTex.clone();
  northRoadTex.needsUpdate = true;
  northRoadTex.repeat.set(1, 4);
  const northRoad = new THREE.Mesh(
    new THREE.BoxGeometry(140, 0.16, 12),
    new THREE.MeshStandardMaterial({ map: northRoadTex, roughness: 0.86 })
  );
  northRoad.position.set(2, groundY - 0.04, -46);
  northRoad.receiveShadow = true;
  groundGroup.add(northRoad);

  // West Road: 校尉胡同
  const westRoad = new THREE.Mesh(
    new THREE.BoxGeometry(10, 0.14, 145),
    new THREE.MeshStandardMaterial({ color: 0x525e6e, roughness: 0.88 })
  );
  westRoad.position.set(-56, groundY - 0.05, 0);
  westRoad.receiveShadow = true;
  groundGroup.add(westRoad);

  // South Road: 帅府园胡同
  const southRoad = new THREE.Mesh(
    new THREE.BoxGeometry(136, 0.14, 10),
    new THREE.MeshStandardMaterial({ color: 0x525e6e, roughness: 0.88 })
  );
  southRoad.position.set(2, groundY - 0.05, 50);
  southRoad.receiveShadow = true;
  groundGroup.add(southRoad);

  // East Drop-off Driveway & White Zebra Crosswalk
  const dropoffLane = new THREE.Mesh(
    new THREE.BoxGeometry(8.5, 0.08, 34),
    new THREE.MeshStandardMaterial({ color: 0x566374, roughness: 0.85 })
  );
  dropoffLane.position.set(53.5, groundY + 0.05, 16);
  dropoffLane.receiveShadow = true;
  groundGroup.add(dropoffLane);

  const crosswalkMat = new THREE.MeshStandardMaterial({
    color: 0xf8fafc,
    roughness: 0.6
  });
  for (let i = 0; i < 6; i++) {
    const stripe = new THREE.Mesh(new THREE.BoxGeometry(4.6, 0.06, 0.72), crosswalkMat);
    stripe.position.set(53.5, groundY + 0.1, 12.8 + i * 1.3);
    groundGroup.add(stripe);
  }

  // Historic PUMCH Old Buildings on South Side (灰墙碧瓦 协和老楼群)
  const oldWallMat = new THREE.MeshStandardMaterial({
    color: 0x9aa5b4,
    roughness: 0.82,
    transparent: isXray,
    opacity: isXray ? 0.78 : 0.96
  });
  const greenTileMat = new THREE.MeshStandardMaterial({
    color: 0x1e6b45,
    roughness: 0.35,
    metalness: 0.16,
    transparent: isXray,
    opacity: isXray ? 0.82 : 0.98
  });
  const ridgeMat = new THREE.MeshStandardMaterial({
    color: 0x14532d,
    roughness: 0.4
  });
  for (const bx of [-26, 20]) {
    const body = new THREE.Mesh(new THREE.BoxGeometry(30, 8.2, 13.5), oldWallMat);
    body.position.set(bx, groundY + 4.1, 66);
    body.castShadow = true;
    body.receiveShadow = true;
    const roof = new THREE.Mesh(new THREE.ConeGeometry(16, 4.5, 4), greenTileMat);
    roof.rotation.y = Math.PI / 4;
    roof.scale.set(1.48, 1, 0.74);
    roof.position.set(bx, groundY + 10.4, 66);
    roof.castShadow = true;
    const ridge = new THREE.Mesh(new THREE.BoxGeometry(20, 0.45, 0.65), ridgeMat);
    ridge.position.set(bx, groundY + 12.6, 66);
    groundGroup.add(body, roof, ridge);
  }

  // Detailed 120 Ambulance parked in North Emergency Bay
  const ambGroup = new THREE.Group();
  const ambWhite = new THREE.MeshStandardMaterial({ color: 0xf8fafc, roughness: 0.28, metalness: 0.1 });
  const ambRed = new THREE.MeshStandardMaterial({ color: 0xdc2626, emissive: 0x991b1b, emissiveIntensity: 0.25, roughness: 0.3 });
  const ambGlass = new THREE.MeshPhysicalMaterial({ color: 0x0f172a, roughness: 0.1, metalness: 0.3, clearcoat: 1.0 });
  const ambWheelMat = new THREE.MeshStandardMaterial({ color: 0x1e293b, roughness: 0.85 });

  const ambBox = new THREE.Mesh(new THREE.BoxGeometry(4.4, 2.35, 2.3), ambWhite);
  ambBox.position.set(-0.7, 1.5, 0);
  ambBox.castShadow = !isXray;
  const ambCab = new THREE.Mesh(new THREE.BoxGeometry(1.7, 1.8, 2.2), ambWhite);
  ambCab.position.set(2.3, 1.22, 0);
  const ambWindshield = new THREE.Mesh(new THREE.BoxGeometry(0.18, 0.75, 1.95), ambGlass);
  ambWindshield.position.set(3.12, 1.58, 0);
  const ambStripe = new THREE.Mesh(new THREE.BoxGeometry(6.15, 0.36, 2.34), ambRed);
  ambStripe.position.set(0.05, 1.25, 0);
  const ambLightL = new THREE.Mesh(
    new THREE.BoxGeometry(0.45, 0.28, 0.65),
    new THREE.MeshStandardMaterial({ color: 0x38bdf8, emissive: 0x0ea5e9, emissiveIntensity: 1.4 })
  );
  ambLightL.position.set(2.1, 2.25, -0.45);
  const ambLightR = new THREE.Mesh(
    new THREE.BoxGeometry(0.45, 0.28, 0.65),
    new THREE.MeshStandardMaterial({ color: 0xf87171, emissive: 0xef4444, emissiveIntensity: 1.4 })
  );
  ambLightR.position.set(2.1, 2.25, 0.45);
  ambGroup.add(ambBox, ambCab, ambWindshield, ambStripe, ambLightL, ambLightR);
  for (const [wx, wz] of [[-1.9, -1.12], [-1.9, 1.12], [2.1, -1.12], [2.1, 1.12]]) {
    const wheel = new THREE.Mesh(new THREE.CylinderGeometry(0.42, 0.42, 0.32, 14), ambWheelMat);
    wheel.rotation.x = Math.PI / 2;
    wheel.position.set(wx, 0.42, wz);
    ambGroup.add(wheel);
  }
  ambGroup.position.set(-14, groundY + 0.04, -36.5);
  groundGroup.add(ambGroup);

  // Layered Architectural Landscaping Trees
  const trunkMat = new THREE.MeshStandardMaterial({ color: 0x6b5341, roughness: 0.9 });
  const crownMat = new THREE.MeshStandardMaterial({
    color: 0x458b60,
    roughness: 0.72,
    transparent: isXray,
    opacity: isXray ? 0.82 : 0.95
  });
  const treeCoords: Array<[number, number]> = [
    [54, -26], [54, -14], [54, -2], [54, 30],
    [34, 38], [18, 38], [2, 38], [-16, 38], [-34, 38],
    [-47, -16], [-47, 2], [-47, 20]
  ];
  for (const [tx, tz] of treeCoords) {
    const trunk = new THREE.Mesh(new THREE.CylinderGeometry(0.24, 0.34, 2.4, 7), trunkMat);
    trunk.position.set(tx, groundY + 1.2, tz);
    const c1 = new THREE.Mesh(new THREE.DodecahedronGeometry(1.75, 1), crownMat);
    c1.position.set(tx, groundY + 3.5, tz);
    c1.castShadow = true;
    const c2 = new THREE.Mesh(new THREE.DodecahedronGeometry(1.25, 1), crownMat);
    c2.position.set(tx + 0.6, groundY + 4.4, tz - 0.4);
    groundGroup.add(trunk, c1, c2);
  }

  // Street Signposts: 东单北大街, 煤渣胡同, 校尉胡同
  const makeRoadSign = (title: string, sub: string, x: number, z: number, rotY: number) => {
    const sign = new THREE.Mesh(
      new THREE.BoxGeometry(10, 2.3, 0.26),
      new THREE.MeshBasicMaterial({
        map: createSignCanvasTexture(title, sub, "#0f3d2e", "#34d399")
      })
    );
    sign.position.set(x, groundY + 3.4, z);
    sign.rotation.y = rotY;
    groundGroup.add(sign);
  };
  makeRoadSign("东单北大街", "DONGDAN NORTH ST.", 57, 36, Math.PI / 2);
  makeRoadSign("煤渣胡同", "MEIZHA HUTONG · 急诊入口", 24, -40, 0);
  makeRoadSign("校尉胡同", "XIAOWEI HUTONG", -50, 30, Math.PI / 2);

  root.add(groundGroup);

  // =========================================================================
  // 2. REAL INTERIOR ARCHITECTURAL FLOOR PLATES, PARTITION WALLS & FURNITURE
  // =========================================================================
  const solidWallMat = new THREE.MeshStandardMaterial({
    color: isXray ? 0xeef3f8 : 0xf1f5f9,
    roughness: 0.52,
    metalness: 0.04,
    transparent: true,
    opacity: isXray ? 0.56 : 0.96
  });
  const frostedGlassMat = new THREE.MeshPhysicalMaterial({
    color: isXray ? 0xcce4f5 : 0xdbeafe,
    roughness: 0.2,
    metalness: 0.06,
    transmission: isXray ? 0 : 0.25,
    transparent: true,
    opacity: isXray ? 0.34 : 0.52
  });
  const railingGlassMat = new THREE.MeshPhysicalMaterial({
    color: 0xbae6fd,
    roughness: 0.1,
    metalness: 0.1,
    transparent: true,
    opacity: isXray ? 0.36 : 0.42
  });
  // Escalator balustrades live outside the per-floor groups, so they get their
  // own clone before the shared floor-material templates are disposed.
  const escalatorRailMat = railingGlassMat.clone();
  const handrailMat = new THREE.MeshStandardMaterial({
    color: 0x94a3b8,
    metalness: 0.72,
    roughness: 0.25
  });
  const baseboardMat = new THREE.MeshStandardMaterial({
    color: 0x64748b,
    roughness: 0.45,
    metalness: 0.25
  });
  const bumperMat = new THREE.MeshStandardMaterial({
    color: 0x1f7aa8,
    roughness: 0.36,
    metalness: 0.14
  });
  const doorFrameMat = new THREE.MeshStandardMaterial({
    color: 0xcbd5e1,
    roughness: 0.28,
    metalness: 0.72
  });
  const marbleColMat = new THREE.MeshPhysicalMaterial({
    color: 0xf1f5f9,
    roughness: 0.22,
    metalness: 0.05,
    clearcoat: 0.45,
    clearcoatRoughness: 0.18
  });
  const planterMat = new THREE.MeshStandardMaterial({ color: 0xe2e8f0, roughness: 0.55 });
  const leafMat = new THREE.MeshStandardMaterial({ color: 0x2f7d4a, roughness: 0.68 });
  const tvFrameMat = new THREE.MeshStandardMaterial({ color: 0x0f172a, roughness: 0.35, metalness: 0.4 });
  const queueTvTextures: THREE.CanvasTexture[] = [];
  const elevDoorTex = createElevatorDoorTexture();
  const elevCallTex = createElevatorCallPanelTexture();
  queueTvTextures.push(elevDoorTex, elevCallTex);
  const elevSteelFrameMat = new THREE.MeshStandardMaterial({
    color: 0x94a3b8,
    roughness: 0.28,
    metalness: 0.72
  });
  const elevDoorMat = new THREE.MeshStandardMaterial({
    map: elevDoorTex,
    roughness: 0.26,
    metalness: 0.65
  });
  const elevWallMat = new THREE.MeshStandardMaterial({
    color: 0xe2e8f0,
    roughness: 0.48,
    metalness: 0.08
  });
  const elevCallMat = new THREE.MeshBasicMaterial({ map: elevCallTex });

  for (const f of FLOOR_DEFS) {
    const fg = new THREE.Group();
    const fy = floorElevation(f.floor, 1.0);
    fg.position.y = fy;
    fg.userData = { floor: f.floor };

    // Clone the three shared transparent floor materials per floor so that
    // focusing / exploding one storey can never rewrite another storey's alpha.
    const floorSolidWallMat = solidWallMat.clone();
    const floorFrostedGlassMat = frostedGlassMat.clone();
    const floorRailingGlassMat = railingGlassMat.clone();

    const addWingSlab = (
      cx: number,
      cz: number,
      w: number,
      d: number,
      tintHex: number,
      edgeHex: number,
      slabOpacity: number
    ) => {
      const geo = new THREE.BoxGeometry(w, 0.34, d);
      const mat = new THREE.MeshPhysicalMaterial({
        color: tintHex,
        map: floorTileTex,
        roughness: isXray ? 0.46 : 0.24,
        metalness: 0.04,
        clearcoat: isXray ? 0 : 0.35,
        clearcoatRoughness: 0.22,
        transparent: true,
        opacity: slabOpacity,
        depthWrite: !isXray
      });
      const slab = new THREE.Mesh(geo, mat);
      slab.position.set(cx, -0.17, cz);
      slab.receiveShadow = true;
      slab.userData = { isSlab: true, baseOpacity: slabOpacity };
      fg.add(slab);

      const wire = new THREE.LineSegments(
        new THREE.EdgesGeometry(geo),
        new THREE.LineBasicMaterial({
          color: edgeHex,
          transparent: true,
          opacity: isXray ? 0.38 : 0.32
        })
      );
      wire.position.copy(slab.position);
      wire.userData = { isWire: true, baseOpacity: isXray ? 0.38 : 0.32 };
      fg.add(wire);
    };

    // East Outpatient Tower (B1 - 8F)
    addWingSlab(26, 1, 32, 46, isXray ? 0xf5f8fb : 0xf4f6f9, isXray ? 0x94a3b8 : 0x38bdf8, isXray ? 0.84 : 0.96);
    // Central Sunlit Atrium Gallery
    addWingSlab(0, 2, 20, 32, isXray ? 0xf8fafc : 0xf8fafc, isXray ? 0x93c5fd : 0x7dd3fc, isXray ? 0.78 : 0.9);

    if (f.wings.includes("SURGICAL_WEST")) {
      addWingSlab(-26, 3, 32, 42, isXray ? 0xf2f6fa : 0xf1f5f9, isXray ? 0x94a3b8 : 0x818cf8, isXray ? 0.84 : 0.95);
    }
    if (f.wings.includes("EMERGENCY_NORTH")) {
      addWingSlab(-1, -22, 46, 16, isXray ? 0xfef5f5 : 0xfef2f2, isXray ? 0xfca5a5 : 0xf87171, isXray ? 0.86 : 0.95);
    }

    // Floor wayfinding corridor color guide strips (East-West spine)
    const stripMat = new THREE.MeshBasicMaterial({
      color: 0x1f7aa8,
      transparent: true,
      opacity: isXray ? 0.22 : 0.36
    });
    const spineStrip = new THREE.Mesh(new THREE.BoxGeometry(58, 0.03, 0.55), stripMat);
    spineStrip.position.set(0, 0.02, 4);
    spineStrip.userData = { isSlab: true, baseOpacity: isXray ? 0.25 : 0.36 };
    fg.add(spineStrip);

    // Indoor Corridor Ceilings, Acoustic Panels, Atrium Marble Columns & Suspended Signs (First-Person!)
    if (!isXray) {
      const ceilMat = new THREE.MeshStandardMaterial({
        color: 0xf8fafc,
        map: ceilingGridTex,
        roughness: 0.72,
        metalness: 0.05,
        side: THREE.DoubleSide
      });
      const ledMat = new THREE.MeshBasicMaterial({ color: 0xffffff });

      // East & West wing ceilings (leave central atrium [-9.5, 9.5] open to skylight!)
      const eastCeil = new THREE.Mesh(new THREE.BoxGeometry(31.5, 0.14, 44), ceilMat);
      eastCeil.position.set(25.5, 4.12, 1);
      eastCeil.userData = { isCeiling: true };
      eastCeil.visible = false;
      fg.add(eastCeil);

      if (f.floor <= 5) {
        const westCeil = new THREE.Mesh(new THREE.BoxGeometry(31.5, 0.14, 40), ceilMat);
        westCeil.position.set(-25.5, 4.12, 3);
        westCeil.userData = { isCeiling: true };
        westCeil.visible = false;
        fg.add(westCeil);
      }

      // Glowing corridor LED strips along East-West walking spine & North-South cross corridors
      for (const lx of [-28, -20, -13, 13, 20, 28, 35]) {
        if (lx < 0 && f.floor > 5) continue;
        const led = new THREE.Mesh(new THREE.BoxGeometry(4.4, 0.07, 0.45), ledMat);
        led.position.set(lx, 4.02, 4);
        led.userData = { isCeiling: true };
        led.visible = false;
        fg.add(led);
      }
      for (const lz of [-10, -2, 10, 16]) {
        const ledE = new THREE.Mesh(new THREE.BoxGeometry(0.45, 0.07, 4.2), ledMat);
        ledE.position.set(19, 4.02, lz);
        ledE.userData = { isCeiling: true };
        ledE.visible = false;
        fg.add(ledE);
        if (f.floor <= 5) {
          const ledW = new THREE.Mesh(new THREE.BoxGeometry(0.45, 0.07, 4.2), ledMat);
          ledW.position.set(-19, 4.02, lz);
          ledW.userData = { isCeiling: true };
          ledW.visible = false;
          fg.add(ledW);
        }
      }

      // Structural Marble Atrium Columns + Potted Indoor Plants (grounded real-world scale!)
      for (const cx of [-9.5, 9.5]) {
        for (const cz of [-10, -1, 9, 17]) {
          const col = new THREE.Mesh(new THREE.CylinderGeometry(0.42, 0.46, 4.15, 16), marbleColMat);
          col.position.set(cx, 2.08, cz);
          col.userData = { isWall: true, baseOpacity: 0.96 };
          fg.add(col);
          colliders.push({
            floor: f.floor,
            minX: cx - 0.55,
            maxX: cx + 0.55,
            minZ: cz - 0.55,
            maxZ: cz + 0.55
          });
        }
      }

      // Potted greenery beside atrium columns on 1F & 2F
      if (f.floor === 1 || f.floor === 2) {
        for (const [px, pz] of [[-7.6, 9], [7.6, 9], [-7.6, 15.5], [7.6, 15.5]]) {
          const pot = new THREE.Mesh(new THREE.CylinderGeometry(0.45, 0.36, 0.65, 12), planterMat);
          pot.position.set(px, 0.33, pz);
          const bush = new THREE.Mesh(new THREE.DodecahedronGeometry(0.62, 1), leafMat);
          bush.position.set(px, 1.05, pz);
          fg.add(pot, bush);
        }
      }

      // Suspended Backlit Ceiling Wayfinding Signboard along central walking spine
      const spineSignTex = createSignCanvasTexture(
        `${f.shortLabel} · ${f.label}`,
        f.floor <= 5 ? "← 西翼检查/手术区   |   东翼门诊大厅 →" : "东翼特需门诊区 · 电梯厅",
        "#0e4f6d",
        "#38bdf8"
      );
      queueTvTextures.push(spineSignTex);
      const spineSign = new THREE.Mesh(
        new THREE.BoxGeometry(0.16, 0.68, 3.8),
        new THREE.MeshBasicMaterial({ map: spineSignTex })
      );
      spineSign.position.set(11.5, 3.25, 4);
      spineSign.userData = { isCeiling: true };
      spineSign.visible = false;
      fg.add(spineSign);
    }

    // Atrium Glass Balustrades on floors 2F–8F
    if (f.floor >= 2) {
      for (const bx of [-9.4, 9.4]) {
        const glassRail = new THREE.Mesh(new THREE.BoxGeometry(0.12, 1.05, 22), floorRailingGlassMat);
        glassRail.position.set(bx, 0.55, 2);
        glassRail.userData = { isWall: true, baseOpacity: isXray ? 0.28 : 0.42 };
        const topRail = new THREE.Mesh(new THREE.BoxGeometry(0.18, 0.1, 22), handrailMat);
        topRail.position.set(bx, 1.1, 2);
        topRail.userData = { isWall: true, baseOpacity: 0.9 };
        fg.add(glassRail, topRail);
      }
    }

    // Architectural Rooms: Partition Walls with Doorway Openings + Frosted Glass + Low-Poly Equipment
    const floorNodes = NAV_NODES.filter((n) => n.floor === f.floor && n.category !== "CORRIDOR");
    for (const node of floorNodes) {
      const bw = Math.max(4.4, (node.w ?? 10) - 1.0);
      const bd = Math.max(4.4, (node.d ?? 8) - 1.0);
      const wallH = node.category === "VERTICAL" ? 3.2 : isXray ? 1.55 : 3.45;
      const tWall = 0.22;

      const zoneColor =
        node.category === "VERTICAL"
          ? 0x2563eb
          : node.category === "EMERGENCY"
            ? 0xdc2626
            : node.category === "PHARMACY"
              ? 0x0d9488
              : node.category === "EXAM" || node.category === "LAB"
                ? 0x4f46e5
                : node.category === "SERVICE"
                  ? 0x0284c7
                  : 0x0891b2;

      // Floor zone highlight mat (clickable & highlightable via roomMeshes!)
      const zoneGeo = new THREE.BoxGeometry(bw, 0.08, bd);
      const zoneMat = new THREE.MeshPhysicalMaterial({
        color: zoneColor,
        emissive: zoneColor,
        emissiveIntensity: isXray ? 0.24 : 0.08,
        roughness: 0.35,
        metalness: 0.05,
        transparent: true,
        opacity: isXray ? 0.28 : 0.24,
        depthWrite: false
      });
      const zoneMesh = new THREE.Mesh(zoneGeo, zoneMat);
      zoneMesh.position.set(node.x, 0.05, node.z);
      zoneMesh.userData = {
        node,
        isRoom: true,
        baseOpacity: isXray ? 0.28 : 0.24,
        baseColor: zoneColor
      };
      fg.add(zoneMesh);
      roomMeshes.set(node.id, zoneMesh);

      const edgeLine = new THREE.LineSegments(
        (() => {
          const edgeSource = new THREE.BoxGeometry(bw, wallH, bd);
          edgeSourceGeometries.push(edgeSource);
          return new THREE.EdgesGeometry(edgeSource);
        })(),
        new THREE.LineBasicMaterial({
          color: isXray ? 0x94a3b8 : zoneColor,
          transparent: true,
          opacity: isXray ? 0.26 : 0.32
        })
      );
      edgeLine.position.set(node.x, wallH / 2 + 0.02, node.z);
      edgeLine.userData = { isWire: true, baseOpacity: isXray ? 0.42 : 0.32 };
      fg.add(edgeLine);
      roomEdgeLines.set(node.id, edgeLine);

      // Architectural Elevator Lobby Portal on each floor (stainless sliding doors + LED floor display + call panel)
      if (!isXray && node.category === "VERTICAL" && (node.id.includes("elev_e") || node.id.includes("elev_w"))) {
        const isEastElev = node.id.includes("elev_e");
        const faceSign = isEastElev ? -1 : 1; // East elevator faces West (-X); West elevator faces East (+X)
        const portalX = node.x + faceSign * 2.15;
        const rotY = isEastElev ? -Math.PI / 2 : Math.PI / 2;

        // Surrounding stone/panel elevator lobby fascia wall
        const fasciaLeft = new THREE.Mesh(new THREE.BoxGeometry(0.28, 3.4, 1.0), elevWallMat);
        fasciaLeft.position.set(portalX, 1.7, node.z - 1.75);
        const fasciaRight = new THREE.Mesh(new THREE.BoxGeometry(0.28, 3.4, 1.0), elevWallMat);
        fasciaRight.position.set(portalX, 1.7, node.z + 1.75);
        const fasciaTop = new THREE.Mesh(new THREE.BoxGeometry(0.28, 1.05, 4.5), elevWallMat);
        fasciaTop.position.set(portalX, 2.88, node.z);
        fg.add(fasciaLeft, fasciaRight, fasciaTop);

        // Brushed stainless-steel outer doorframe (jambs + header + sill)
        const jambL = new THREE.Mesh(new THREE.BoxGeometry(0.36, 2.38, 0.16), elevSteelFrameMat);
        jambL.position.set(portalX, 1.19, node.z - 1.18);
        const jambR = new THREE.Mesh(new THREE.BoxGeometry(0.36, 2.38, 0.16), elevSteelFrameMat);
        jambR.position.set(portalX, 1.19, node.z + 1.18);
        const header = new THREE.Mesh(new THREE.BoxGeometry(0.38, 0.18, 2.52), elevSteelFrameMat);
        header.position.set(portalX, 2.38, node.z);
        const sill = new THREE.Mesh(new THREE.BoxGeometry(0.42, 0.04, 2.45), elevSteelFrameMat);
        sill.position.set(portalX, 0.02, node.z);
        fg.add(jambL, jambR, header, sill);

        // Brushed stainless-steel double sliding elevator doors
        const doors = new THREE.Mesh(new THREE.BoxGeometry(0.12, 2.28, 2.2), elevDoorMat);
        doors.position.set(portalX - faceSign * 0.04, 1.15, node.z);
        fg.add(doors);

        // LED Floor Indicator Display centered above elevator doors
        const dispTex = createElevatorDisplayTexture(
          f.shortLabel,
          isEastElev ? "东侧客梯 · B1-8F" : "西侧医技梯 · B1-5F"
        );
        queueTvTextures.push(dispTex);
        const dispBox = new THREE.Mesh(new THREE.BoxGeometry(0.1, 0.48, 1.38), tvFrameMat);
        dispBox.position.set(portalX + faceSign * 0.16, 2.82, node.z);
        const dispFace = new THREE.Mesh(
          new THREE.PlaneGeometry(1.3, 0.42),
          new THREE.MeshBasicMaterial({ map: dispTex })
        );
        dispFace.position.set(portalX + faceSign * 0.22, 2.82, node.z);
        dispFace.rotation.y = rotY;
        fg.add(dispBox, dispFace);

        // Wall-mounted Up/Down Call Button Panel beside the doorframe
        const callBox = new THREE.Mesh(new THREE.BoxGeometry(0.08, 0.42, 0.22), elevSteelFrameMat);
        callBox.position.set(portalX + faceSign * 0.16, 1.25, node.z + 1.5);
        const callFace = new THREE.Mesh(new THREE.PlaneGeometry(0.19, 0.38), elevCallMat);
        callFace.position.set(portalX + faceSign * 0.21, 1.25, node.z + 1.5);
        callFace.rotation.y = rotY;
        fg.add(callBox, callFace);
      }

      // Build real partition walls with doorway opening facing the central spine (or South for North Emergency wing)
      const isOpenLobbyAmenity =
        node.category === "AMENITY" && node.amenityKind !== "RESTROOM";
      if (node.category !== "VERTICAL" && node.category !== "ENTRANCE" && !isOpenLobbyAmenity) {
        const lowerH = wallH * 0.56;
        const upperH = wallH * 0.44;
        const addWallSeg = (wx: number, wz: number, sx: number, sz: number) => {
          const low = new THREE.Mesh(new THREE.BoxGeometry(sx, lowerH, sz), floorSolidWallMat);
          low.position.set(wx, lowerH / 2 + 0.02, wz);
          low.castShadow = !isXray;
          low.userData = { isWall: true, baseOpacity: isXray ? 0.28 : 0.96 };
          const up = new THREE.Mesh(
            new THREE.BoxGeometry(sx * 0.85, upperH, sz * 0.85),
            floorFrostedGlassMat
          );
          up.position.set(wx, lowerH + upperH / 2 + 0.02, wz);
          up.userData = { isWall: true, baseOpacity: isXray ? 0.22 : 0.52 };
          fg.add(low, up);

          if (!isXray) {
            // Architectural baseboard + hospital teal anti-collision handrail bumper
            const base = new THREE.Mesh(new THREE.BoxGeometry(sx + 0.04, 0.14, sz + 0.04), baseboardMat);
            base.position.set(wx, 0.08, wz);
            base.userData = { isWall: true, baseOpacity: 0.96 };
            const bumper = new THREE.Mesh(new THREE.BoxGeometry(sx + 0.08, 0.11, sz + 0.08), bumperMat);
            bumper.position.set(wx, 0.94, wz);
            bumper.userData = { isWall: true, baseOpacity: 0.96 };
            fg.add(base, bumper);

            // Register wall AABB for smooth first-person collision & wall-sliding
            colliders.push({
              floor: f.floor,
              minX: wx - sx / 2,
              maxX: wx + sx / 2,
              minZ: wz - sz / 2,
              maxZ: wz + sz / 2
            });
          }
        };

        if (node.wing === "EMERGENCY_NORTH") {
          const doorW = Math.min(4.6, bw * 0.35);
          const jambW = Math.max(0.6, (bw - doorW) / 2);
          // Solid North, West, East walls; doorway opens on South wall toward Atrium
          addWallSeg(node.x, node.z - bd / 2, bw, tWall);
          addWallSeg(node.x - bw / 2, node.z, tWall, bd);
          addWallSeg(node.x + bw / 2, node.z, tWall, bd);
          const southZ = node.z + bd / 2;
          addWallSeg(node.x - bw / 2 + jambW / 2, southZ, jambW, tWall);
          addWallSeg(node.x + bw / 2 - jambW / 2, southZ, jambW, tWall);
        } else {
          // Back wall, North wall, South wall
          const doorOnWest = node.x > 0; // East wing rooms open toward West corridor
          const doorW = Math.min(3.4, bd * 0.42);
          const jambD = Math.max(0.6, (bd - doorW) / 2);

          // North & South side walls
          addWallSeg(node.x, node.z - bd / 2, bw, tWall);
          addWallSeg(node.x, node.z + bd / 2, bw, tWall);

          const doorWallX = doorOnWest ? node.x - bw / 2 : node.x + bw / 2;
          if (doorOnWest) {
            // Solid East back wall
            addWallSeg(node.x + bw / 2, node.z, tWall, bd);
            // Split West wall with doorway opening
            addWallSeg(doorWallX, node.z - bd / 2 + jambD / 2, tWall, jambD);
            addWallSeg(doorWallX, node.z + bd / 2 - jambD / 2, tWall, jambD);
          } else {
            // Solid West back wall
            addWallSeg(node.x - bw / 2, node.z, tWall, bd);
            // Split East wall with doorway opening
            addWallSeg(doorWallX, node.z - bd / 2 + jambD / 2, tWall, jambD);
            addWallSeg(doorWallX, node.z + bd / 2 - jambD / 2, tWall, jambD);
          }

          if (!isXray) {
            // Brushed aluminum doorway lintel + side jamb posts
            const lintel = new THREE.Mesh(new THREE.BoxGeometry(0.3, 0.24, doorW + 0.2), doorFrameMat);
            lintel.position.set(doorWallX, 2.45, node.z);
            lintel.userData = { isWall: true, baseOpacity: 0.98 };
            for (const jz of [-doorW / 2, doorW / 2]) {
              const post = new THREE.Mesh(new THREE.BoxGeometry(0.28, 2.45, 0.14), doorFrameMat);
              post.position.set(doorWallX, 1.23, node.z + jz);
              post.userData = { isWall: true, baseOpacity: 0.98 };
              fg.add(post);
            }
            fg.add(lintel);

            // Wall-mounted glowing hospital queue call TV screen beside doorway
            const tvTex = createQueueScreenTexture(node.shortName, node.roomNo ?? f.shortLabel);
            queueTvTextures.push(tvTex);
            const tvOffsetX = doorOnWest ? doorWallX - 0.18 : doorWallX + 0.18;
            const tvZ = node.z - doorW / 2 - Math.min(0.9, jambD * 0.45);
            const tvBox = new THREE.Mesh(new THREE.BoxGeometry(0.08, 0.72, 1.16), tvFrameMat);
            tvBox.position.set(tvOffsetX, 2.02, tvZ);
            const tvFace = new THREE.Mesh(
              new THREE.PlaneGeometry(1.06, 0.62),
              new THREE.MeshBasicMaterial({ map: tvTex })
            );
            tvFace.position.set(tvOffsetX + (doorOnWest ? -0.05 : 0.05), 2.02, tvZ);
            tvFace.rotation.y = doorOnWest ? -Math.PI / 2 : Math.PI / 2;
            fg.add(tvBox, tvFace);
          }
        }

        // Populate low-poly interior medical equipment
        populateRoomFurniture(fg, node, isXray);
      }

      if (!isXray && node.category !== "VERTICAL") {
        const label = createRoomLabelSprite(node.shortName, node.roomNo ? `${node.roomNo}室` : undefined);
        label.position.set(node.x, wallH + 1.35, node.z);
        label.userData = { isLabel: true, baseOpacity: 0.96 };
        fg.add(label);

        // Overhead Illuminated Corridor Lightbox Sign right above doorway (for First-Person immersion!)
        const doorSign = createRoomLabelSprite(
          node.shortName,
          node.roomNo ? `${node.roomNo}室` : f.shortLabel
        );
        const signX = node.x > 0 ? node.x - bw / 2 - 0.55 : node.x + bw / 2 + 0.55;
        doorSign.scale.set(4.8, 1.45, 1);
        doorSign.position.set(signX, 2.95, node.z);
        doorSign.userData = { isDoorSign: true };
        doorSign.visible = false;
        fg.add(doorSign);
      }
    }

    floorGroups.set(f.floor, fg);
    root.add(fg);
  }

  // The shared transparent floor material templates were only factories for the
  // per-storey clones above; release them now that no mesh references them.
  solidWallMat.dispose();
  frostedGlassMat.dispose();
  railingGlassMat.dispose();

  // =========================================================================
  // 3. ARCHITECTURAL CURTAIN-WALL EXTERIOR SHELL (InstancedMesh 3D Mullions
  //    + Stone Spandrel Ledges + Recessed Low-E Glass + 9F-11F Crown)
  // =========================================================================
  const mullionTransforms: BoxTransform[] = [];
  const spandrelTransforms: BoxTransform[] = [];

  const glassMat = new THREE.MeshPhysicalMaterial({
    color: isXray ? 0x8cb8d6 : 0x6b93b5,
    roughness: 0.08,
    metalness: 0.14,
    clearcoat: 1.0,
    clearcoatRoughness: 0.06,
    envMapIntensity: 1.35,
    transparent: true,
    opacity: isXray ? 0.24 : 0.42,
    side: THREE.DoubleSide,
    depthWrite: false
  });

  const addCurtainWallWing = (
    cx: number,
    cz: number,
    w: number,
    d: number,
    yBottom: number,
    yTop: number,
    floorCount: number,
    accentHex: number
  ) => {
    const h = yTop - yBottom;
    const cy = yBottom + h / 2;

    // Recessed Low-E Glass Curtain Box (slightly inset from mullions for real depth!)
    const gw = w - 0.5;
    const gd = d - 0.5;
    const glassBox = new THREE.Mesh(new THREE.BoxGeometry(gw, h, gd), glassMat);
    glassBox.position.set(cx, cy, cz);
    glassBox.userData = { isShellGlass: true, baseOpacity: isXray ? 0.14 : 0.42 };
    exteriorShellGroup.add(glassBox);

    // 3D Vertical Curtain-Wall Mullions (protruding dark charcoal piers)
    const spacing = 3.2;
    const colsX = Math.max(2, Math.round(w / spacing));
    const stepX = w / colsX;
    for (let i = 0; i <= colsX; i++) {
      const mx = cx - w / 2 + i * stepX;
      const isCorner = i === 0 || i === colsX;
      const mw = isCorner ? 0.55 : 0.24;
      const md = isCorner ? 0.55 : 0.42;
      // North & South facades
      mullionTransforms.push({ x: mx, y: cy, z: cz - d / 2, sx: mw, sy: h, sz: md });
      mullionTransforms.push({ x: mx, y: cy, z: cz + d / 2, sx: mw, sy: h, sz: md });
    }

    const colsZ = Math.max(2, Math.round(d / spacing));
    const stepZ = d / colsZ;
    for (let i = 1; i < colsZ; i++) {
      const mz = cz - d / 2 + i * stepZ;
      // East & West facades
      mullionTransforms.push({ x: cx + w / 2, y: cy, z: mz, sx: 0.42, sy: h, sz: 0.24 });
      mullionTransforms.push({ x: cx - w / 2, y: cy, z: mz, sx: 0.42, sy: h, sz: 0.24 });
    }

    // 3D Horizontal Stone Spandrel Ledges at every floor level
    const floorStep = h / Math.max(1, floorCount);
    for (let fl = 0; fl <= floorCount; fl++) {
      const sy = yBottom + fl * floorStep;
      const bandH = fl === floorCount ? 1.1 : 0.62;
      const overhang = fl === floorCount ? 0.75 : 0.35;
      // North & South horizontal bands
      spandrelTransforms.push({ x: cx, y: sy, z: cz - d / 2, sx: w + overhang, sy: bandH, sz: 0.55 });
      spandrelTransforms.push({ x: cx, y: sy, z: cz + d / 2, sx: w + overhang, sy: bandH, sz: 0.55 });
      // East & West horizontal bands
      spandrelTransforms.push({ x: cx + w / 2, y: sy, z: cz, sx: 0.55, sy: bandH, sz: d + overhang });
      spandrelTransforms.push({ x: cx - w / 2, y: sy, z: cz, sx: 0.55, sy: bandH, sz: d + overhang });
    }

    // Crisp wireframe edge outline (especially vivid in X-Ray mode)
    const outlineSource = new THREE.BoxGeometry(w, h, d);
    edgeSourceGeometries.push(outlineSource);
    const outline = new THREE.LineSegments(
      new THREE.EdgesGeometry(outlineSource),
      new THREE.LineBasicMaterial({
        color: accentHex,
        transparent: true,
        opacity: isXray ? 0.52 : 0.2
      })
    );
    outline.position.set(cx, cy, cz);
    outline.userData = { isShellWire: true, baseOpacity: isXray ? 0.52 : 0.2 };
    exteriorShellGroup.add(outline);
  };

  // East Outpatient Tower (1F–8F)
  addCurtainWallWing(26, 1, 32.6, 46.6, y1F, yTopEast, 8, 0x38bdf8);
  // East Tower Stepped Upper Crown (9F–11F Silhouette representing full 11F above-ground profile!)
  addCurtainWallWing(26, 1, 25.0, 36.0, yTopEast + 0.4, yTopEast + 11.2, 3, 0x38bdf8);
  // West Surgical / Tech Wing (1F–5F)
  addCurtainWallWing(-26, 3, 32.6, 42.6, y1F, yTopWest, 5, 0x818cf8);
  // North Emergency Wing (1F–2F)
  addCurtainWallWing(-1, -22, 46.6, 16.6, y1F, yTopEmerg, 2, 0xf87171);

  const mullionMat = new THREE.MeshStandardMaterial({
    color: isXray ? 0x516072 : 0x334155,
    roughness: 0.38,
    metalness: 0.46,
    transparent: true,
    opacity: isXray ? 0.64 : 0.96
  });
  const spandrelMat = new THREE.MeshStandardMaterial({
    color: isXray ? 0xd5dfe9 : 0xcbd5e1,
    roughness: 0.45,
    metalness: 0.22,
    transparent: true,
    opacity: isXray ? 0.72 : 0.96
  });

  const mullionInstanced = createInstancedBoxes(mullionTransforms, mullionMat, true, true);
  mullionInstanced.userData = { isShellSolid: true, baseOpacity: isXray ? 0.64 : 0.96 };
  const spandrelInstanced = createInstancedBoxes(spandrelTransforms, spandrelMat, true, true);
  spandrelInstanced.userData = { isShellSolid: true, baseOpacity: isXray ? 0.72 : 0.96 };
  exteriorShellGroup.add(mullionInstanced, spandrelInstanced);

  // Signature PUMCH Overhanging Crown Cap atop 11F East Tower
  const crownCap = new THREE.Mesh(
    new THREE.BoxGeometry(27.6, 0.85, 38.6),
    new THREE.MeshStandardMaterial({
      color: isXray ? 0x266353 : 0x1f4d3a,
      roughness: 0.36,
      metalness: 0.28,
      transparent: true,
      opacity: isXray ? 0.78 : 0.96
    })
  );
  crownCap.position.set(26, yTopEast + 11.75, 1);
  crownCap.userData = { isShellSolid: true, baseOpacity: isXray ? 0.78 : 0.96 };
  exteriorShellGroup.add(crownCap);

  // West Surgical Wing Roof: Helipad "H" + Mechanical Cooling Towers & Penthouse
  const roofPadMat = new THREE.MeshStandardMaterial({
    color: isXray ? 0x94a3b8 : 0x64748b,
    roughness: 0.7,
    transparent: true,
    opacity: isXray ? 0.72 : 0.96
  });
  const westRoofDeck = new THREE.Mesh(new THREE.BoxGeometry(31.8, 0.45, 41.8), roofPadMat);
  westRoofDeck.position.set(-26, yTopWest + 0.25, 3);
  westRoofDeck.receiveShadow = true;
  westRoofDeck.userData = { isShellSolid: true, baseOpacity: isXray ? 0.72 : 0.96 };
  exteriorShellGroup.add(westRoofDeck);

  const helipadDisc = new THREE.Mesh(
    new THREE.CylinderGeometry(7.0, 7.2, 0.42, 32),
    new THREE.MeshStandardMaterial({
      color: 0x475569,
      roughness: 0.65,
      transparent: true,
      opacity: isXray ? 0.85 : 0.98
    })
  );
  helipadDisc.position.set(-26, yTopWest + 0.68, 8);
  helipadDisc.userData = { isShellSolid: true, baseOpacity: isXray ? 0.6 : 0.98 };
  const helipadRing = new THREE.Mesh(
    new THREE.RingGeometry(5.5, 6.2, 32),
    new THREE.MeshBasicMaterial({ color: 0xfacc15, side: THREE.DoubleSide })
  );
  helipadRing.rotation.x = -Math.PI / 2;
  helipadRing.position.set(-26, yTopWest + 0.92, 8);
  const hMat = new THREE.MeshBasicMaterial({ color: 0xf8fafc });
  const hLeft = new THREE.Mesh(new THREE.BoxGeometry(0.75, 0.1, 4.8), hMat);
  const hRight = new THREE.Mesh(new THREE.BoxGeometry(0.75, 0.1, 4.8), hMat);
  const hBar = new THREE.Mesh(new THREE.BoxGeometry(3.2, 0.1, 0.75), hMat);
  hLeft.position.set(-27.5, yTopWest + 0.94, 8);
  hRight.position.set(-24.5, yTopWest + 0.94, 8);
  hBar.position.set(-26, yTopWest + 0.94, 8);
  exteriorShellGroup.add(helipadDisc, helipadRing, hLeft, hRight, hBar);

  // Rooftop HVAC Cooling Towers & Equipment Penthouse (North end of West Surgical Roof)
  const hvacMat = new THREE.MeshStandardMaterial({
    color: isXray ? 0x94a3b8 : 0x64748b,
    roughness: 0.52,
    metalness: 0.32,
    transparent: true,
    opacity: isXray ? 0.72 : 0.94
  });
  const penthouse = new THREE.Mesh(new THREE.BoxGeometry(11, 2.8, 7.5), hvacMat);
  penthouse.position.set(-22, yTopWest + 1.85, -10);
  penthouse.userData = { isShellSolid: true, baseOpacity: isXray ? 0.72 : 0.94 };
  exteriorShellGroup.add(penthouse);
  for (const cz of [-11.5, -7.8]) {
    const tower = new THREE.Mesh(new THREE.CylinderGeometry(1.4, 1.5, 2.2, 16), hvacMat);
    tower.position.set(-32.5, yTopWest + 1.55, cz);
    tower.userData = { isShellSolid: true, baseOpacity: isXray ? 0.72 : 0.94 };
    exteriorShellGroup.add(tower);
  }

  // Central Glazed Atrium Space-Frame Skylight Roof (pitched glass skylight + steel ribs)
  const skylightY = floorElevation(5, 1.0) + 4.3;
  const skyRoofMat = new THREE.MeshPhysicalMaterial({
    color: 0xaad4f5,
    roughness: 0.08,
    metalness: 0.12,
    clearcoat: 1.0,
    transparent: true,
    opacity: isXray ? 0.32 : 0.4
  });
  const canopyGlassMat = new THREE.MeshPhysicalMaterial({
    color: 0xaad4f5,
    roughness: 0.08,
    metalness: 0.12,
    clearcoat: 1.0,
    transparent: true,
    opacity: isXray ? 0.44 : 0.55
  });
  const trussRibMat = new THREE.MeshStandardMaterial({
    color: 0x475569,
    metalness: 0.6,
    roughness: 0.3,
    transparent: true,
    opacity: 0.55
  });
  const trussBeamMat = new THREE.MeshStandardMaterial({
    color: 0x475569,
    metalness: 0.6,
    roughness: 0.3,
    transparent: true,
    opacity: isXray ? 0.76 : 0.94
  });

  const skyLeft = new THREE.Mesh(new THREE.BoxGeometry(10.6, 0.22, 32), skyRoofMat);
  skyLeft.position.set(-5.0, skylightY + 1.0, 2);
  skyLeft.rotation.z = 0.2;
  skyLeft.userData = { isShellGlass: true, baseOpacity: isXray ? 0.32 : 0.4 };
  const skyRight = new THREE.Mesh(new THREE.BoxGeometry(10.6, 0.22, 32), skyRoofMat);
  skyRight.position.set(5.0, skylightY + 1.0, 2);
  skyRight.rotation.z = -0.2;
  skyRight.userData = { isShellGlass: true, baseOpacity: isXray ? 0.32 : 0.4 };
  exteriorShellGroup.add(skyLeft, skyRight);

  for (let rz = -12; rz <= 16; rz += 5.6) {
    const ribL = new THREE.Mesh(new THREE.BoxGeometry(10.8, 0.35, 0.32), trussRibMat);
    ribL.position.set(-5.0, skylightY + 0.92, rz);
    ribL.rotation.z = 0.2;
    ribL.userData = { isShellSolid: true, baseOpacity: 0.55 };
    const ribR = new THREE.Mesh(new THREE.BoxGeometry(10.8, 0.35, 0.32), trussRibMat);
    ribR.position.set(5.0, skylightY + 0.92, rz);
    ribR.rotation.z = -0.2;
    ribR.userData = { isShellSolid: true, baseOpacity: 0.55 };
    exteriorShellGroup.add(ribL, ribR);
  }

  // East Main Outpatient Steel-Truss Glass Canopy + 3D Illuminated Signboard
  const canopyGlass = new THREE.Mesh(new THREE.BoxGeometry(8.8, 0.22, 18), canopyGlassMat);
  canopyGlass.position.set(46.7, y1F + 4.5, 16);
  canopyGlass.userData = { isShellGlass: true, baseOpacity: isXray ? 0.44 : 0.55 };
  exteriorShellGroup.add(canopyGlass);

  // Steel truss beams & twin columns
  for (const bz of [8.2, 13.4, 18.6, 23.8]) {
    const beam = new THREE.Mesh(new THREE.BoxGeometry(9.0, 0.32, 0.28), trussBeamMat);
    beam.position.set(46.7, y1F + 4.35, bz);
    beam.userData = { isShellSolid: true, baseOpacity: 0.94 };
    exteriorShellGroup.add(beam);

    // Diagonal tension rod from 2F wall to outer canopy edge
    const pA = new THREE.Vector3(42.3, y1F + 7.2, bz);
    const pB = new THREE.Vector3(50.6, y1F + 4.5, bz);
    const dir = new THREE.Vector3().subVectors(pB, pA);
    const rod = new THREE.Mesh(new THREE.CylinderGeometry(0.06, 0.06, dir.length(), 8), trussBeamMat);
    rod.position.copy(pA).addScaledVector(dir, 0.5);
    rod.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), dir.clone().normalize());
    rod.userData = { isShellSolid: true, baseOpacity: 0.94 };
    exteriorShellGroup.add(rod);
  }
  const fasciaBeam = new THREE.Mesh(new THREE.BoxGeometry(0.42, 0.65, 18.2), trussBeamMat);
  fasciaBeam.position.set(51.0, y1F + 4.45, 16);
  fasciaBeam.userData = { isShellSolid: true, baseOpacity: 0.94 };
  exteriorShellGroup.add(fasciaBeam);

  for (const pz of [9.0, 23.0]) {
    const pillar = new THREE.Mesh(new THREE.CylinderGeometry(0.32, 0.36, 4.4, 14), trussBeamMat);
    pillar.position.set(50.3, y1F + 2.2, pz);
    pillar.castShadow = !isXray;
    pillar.userData = { isShellSolid: true, baseOpacity: 0.94 };
    exteriorShellGroup.add(pillar);
  }

  const mainSign = new THREE.Mesh(
    new THREE.BoxGeometry(0.45, 2.6, 15.6),
    new THREE.MeshBasicMaterial({
      map: createSignCanvasTexture("北京协和医院 · 新门诊楼", "PUMCH DONGDAN OUTPATIENT", "#0b3b2e", "#34d399")
    })
  );
  mainSign.position.set(51.1, y1F + 6.05, 16);
  exteriorShellGroup.add(mainSign);

  // North Emergency Wing Canopy + Glowing Red Cross + Fascia Sign
  const emergCanopy = new THREE.Mesh(
    new THREE.BoxGeometry(17, 0.48, 6.8),
    new THREE.MeshStandardMaterial({ color: 0x991b1b, roughness: 0.35, metalness: 0.28 })
  );
  emergCanopy.position.set(-4, y1F + 3.9, -33.7);
  const emergSign = new THREE.Mesh(
    new THREE.BoxGeometry(15, 2.35, 0.4),
    new THREE.MeshBasicMaterial({
      map: createSignCanvasTexture("急诊科 EMERGENCY", "24H 绿色生命通道 · 煤渣胡同入口", "#7f1d1d", "#fca5a5")
    })
  );
  emergSign.position.set(-4, y1F + 5.25, -37.0);
  const crossMat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    emissive: 0xef4444,
    emissiveIntensity: 1.25
  });
  const c1 = new THREE.Mesh(new THREE.BoxGeometry(5.2, 0.45, 1.45), crossMat);
  const c2 = new THREE.Mesh(new THREE.BoxGeometry(1.45, 0.45, 5.2), crossMat);
  c1.position.set(-4, yTopEmerg + 0.85, -22);
  c2.position.set(-4, yTopEmerg + 0.85, -22);
  exteriorShellGroup.add(emergCanopy, emergSign, c1, c2);

  root.add(exteriorShellGroup);

  // =========================================================================
  // 4. VERTICAL CIRCULATION (27-Elevator Bank Shafts + B1–8F Stepped Escalators)
  // =========================================================================
  const eastH = yTopEast - yB1;
  const westH = yTopWest - yB1;

  const makeShaft = (x: number, z: number, h: number) => {
    const shaft = new THREE.Mesh(
      new THREE.BoxGeometry(4.3, h, 4.3),
      new THREE.MeshPhysicalMaterial({
        color: 0xdbeafe,
        roughness: 0.12,
        metalness: 0.08,
        clearcoat: 0.9,
        transparent: true,
        opacity: isXray ? 0.18 : 0.16,
        depthWrite: false
      })
    );
    shaft.position.set(x, yB1 + h / 2, z);

    // 4 structural brushed-steel corner columns + 2 vertical guide rails
    const railMat = new THREE.MeshStandardMaterial({
      color: 0x64748b,
      roughness: 0.32,
      metalness: 0.72
    });
    for (const dx of [-2.12, 2.12]) {
      for (const dz of [-2.12, 2.12]) {
        const col = new THREE.Mesh(new THREE.BoxGeometry(0.16, h, 0.16), railMat);
        col.position.set(x + dx, yB1 + h / 2, z + dz);
        root.add(col);
      }
    }
    for (const dz of [-1.75, 1.75]) {
      const guide = new THREE.Mesh(new THREE.BoxGeometry(0.08, h, 0.12), railMat);
      guide.position.set(x, yB1 + h / 2, z + dz);
      root.add(guide);
    }

    root.add(shaft);
    return shaft;
  };
  const eastShaft = makeShaft(15, 4, eastH);
  const westShaft = makeShaft(-15, 4, westH);

  // Realistic Panoramic Hospital Elevator Cab (brushed steel base/crown + glass cab + warm interior light)
  const buildElevatorCab = () => {
    const cabBaseMat = new THREE.MeshStandardMaterial({
      color: 0x475569,
      roughness: 0.35,
      metalness: 0.65
    });
    const cabGlassMat = new THREE.MeshPhysicalMaterial({
      color: 0xe0f2fe,
      roughness: 0.1,
      metalness: 0.1,
      clearcoat: 1.0,
      transparent: true,
      opacity: 0.55
    });
    const cabLightMat = new THREE.MeshBasicMaterial({ color: 0xfffbeb });
    const cab = new THREE.Mesh(new THREE.BoxGeometry(3.3, 0.24, 3.3), cabBaseMat);

    const glassBody = new THREE.Mesh(new THREE.BoxGeometry(3.15, 2.15, 3.15), cabGlassMat);
    glassBody.position.y = 1.18;
    const roof = new THREE.Mesh(new THREE.BoxGeometry(3.32, 0.22, 3.32), cabBaseMat);
    roof.position.y = 2.34;
    const ceilLight = new THREE.Mesh(new THREE.BoxGeometry(2.2, 0.06, 2.2), cabLightMat);
    ceilLight.position.y = 2.22;
    cab.add(glassBody, roof, ceilLight);
    return cab;
  };
  const eastCar = buildElevatorCab();
  const westCar = buildElevatorCab();
  root.add(eastCar, westCar);

  const elevatorCars = [
    { mesh: eastCar, x: 15, z: 4, minY: yB1 + 1.2, maxY: yTopEast - 2.4, speed: 0.42, phase: 0 },
    { mesh: westCar, x: -15, z: 4, minY: yB1 + 1.2, maxY: yTopWest - 2.4, speed: 0.56, phase: 2.1 }
  ];

  // Realistic Stepped Escalators in Central Atrium (B1–8F)
  const escTrussMat = new THREE.MeshStandardMaterial({
    color: 0x64748b,
    metalness: 0.55,
    roughness: 0.35,
    transparent: true,
    opacity: isXray ? 0.72 : 0.92
  });
  const escStepMat = new THREE.MeshStandardMaterial({
    color: 0x475569,
    roughness: 0.5
  });

  const escFloorOrder = [-1, 1, 2, 3, 4, 5, 6, 7, 8];
  for (let i = 0; i < escFloorOrder.length - 1; i++) {
    const yFrom = floorElevation(escFloorOrder[i], 1.0);
    const yTo = floorElevation(escFloorOrder[i + 1], 1.0);
    const xStart = i % 2 === 0 ? -4.2 : 4.2;
    const xEnd = i % 2 === 0 ? 4.2 : -4.2;
    const p1 = new THREE.Vector3(xStart, yFrom + 0.25, -6);
    const p2 = new THREE.Vector3(xEnd, yTo + 0.25, -6);
    const dir = new THREE.Vector3().subVectors(p2, p1);
    const len = dir.length();
    const quat = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(1, 0, 0), dir.clone().normalize());

    // Side truss deck
    const deck = new THREE.Mesh(new THREE.BoxGeometry(len, 0.32, 2.2), escTrussMat);
    deck.position.copy(p1).addScaledVector(dir, 0.5);
    deck.quaternion.copy(quat);
    root.add(deck);

    // Glass side balustrades
    for (const dz of [-1.05, 1.05]) {
      const bal = new THREE.Mesh(new THREE.BoxGeometry(len, 0.95, 0.08), escalatorRailMat);
      bal.position.copy(deck.position).add(new THREE.Vector3(0, 0.55, dz));
      bal.quaternion.copy(quat);
      root.add(bal);
    }

    // Stepped treads along incline
    const steps = 10;
    for (let s = 1; s < steps; s++) {
      const frac = s / steps;
      const stepMesh = new THREE.Mesh(new THREE.BoxGeometry(0.62, 0.16, 1.85), escStepMat);
      stepMesh.position.lerpVectors(p1, p2, frac);
      stepMesh.position.y += 0.2;
      root.add(stepMesh);
    }
  }

  // =========================================================================
  // 5. EXPLODE & FLOOR FOCUS CONTROLLER
  // =========================================================================
  const updateExplode = (
    explode: number,
    focusedFloor: number | null,
    shellOpacity?: number,
    firstPersonMode = false
  ) => {
    const effectiveShellFactor = firstPersonMode
      ? 0.78
      : shellOpacity !== undefined
        ? shellOpacity
        : explode > 1.15
          ? 0.06
          : focusedFloor !== null
            ? 0.12
            : 1.0;

    exteriorShellGroup.visible = effectiveShellFactor > 0.02;
    groundGroup.visible = firstPersonMode
      ? focusedFloor === null || focusedFloor >= 1
      : focusedFloor === null || focusedFloor >= 1;

    exteriorShellGroup.traverse((obj) => {
      const m = (obj as THREE.Mesh).material as (THREE.Material & { opacity?: number }) | undefined;
      const baseOp = obj.userData?.baseOpacity;
      if (m && typeof baseOp === "number" && typeof m.opacity === "number") {
        const factor = obj.userData?.isShellSolid && isXray
          ? Math.max(0.18, effectiveShellFactor)
          : effectiveShellFactor;
        m.opacity = baseOp * factor;
      }
    });

    for (const [floorNum, fg] of floorGroups.entries()) {
      fg.position.y = floorElevation(floorNum, explode);
      const focused = focusedFloor === null || focusedFloor === floorNum;
      if (firstPersonMode) {
        fg.visible = true;
      } else {
        fg.visible = focusedFloor !== null && effectiveShellFactor <= 0.02 ? focused : true;
      }
      fg.traverse((obj) => {
        if (obj.userData?.isCeiling) {
          obj.visible = firstPersonMode;
          return;
        }
        if (obj.userData?.isDoorSign) {
          obj.visible = firstPersonMode;
          return;
        }
        if (obj.userData?.isLabel) {
          obj.visible = firstPersonMode
            ? false
            : focusedFloor !== null
              ? floorNum === focusedFloor
              : explode > 1.12;
          return;
        }
        if ((obj as THREE.Mesh).isMesh || (obj as THREE.LineSegments).isLineSegments) {
          const mat = (obj as THREE.Mesh).material as THREE.Material & { opacity?: number };
          const baseOp = obj.userData?.baseOpacity;
          if (typeof baseOp === "number" && typeof mat.opacity === "number") {
            mat.opacity = firstPersonMode || focused ? baseOp : Math.max(0.025, baseOp * 0.09);
          }
        }
      });
    }

    const newMinY = floorElevation(-1, explode) + 1.2;
    elevatorCars[0].minY = newMinY;
    elevatorCars[0].maxY = floorElevation(8, explode) + 2.0;
    elevatorCars[1].minY = newMinY;
    elevatorCars[1].maxY = floorElevation(5, explode) + 2.0;
  };

  const dispose = () => {
    const textures = new Set<THREE.Texture>();
    const disposeMaterial = (material: THREE.Material | THREE.Material[] | undefined) => {
      if (!material) return;
      const list = Array.isArray(material) ? material : [material];
      for (const mat of list) {
        const map = (mat as THREE.MeshStandardMaterial).map;
        if (map) textures.add(map);
        mat.dispose();
      }
    };
    root.traverse((obj) => {
      const mesh = obj as THREE.Mesh & { material?: THREE.Material | THREE.Material[] };
      if (mesh.geometry) mesh.geometry.dispose();
      disposeMaterial(mesh.material);
    });
    for (const geo of edgeSourceGeometries) geo.dispose();
    textures.add(floorTileTex);
    if (ceilingGridTex) textures.add(ceilingGridTex);
    textures.add(roadTex);
    for (const tex of queueTvTextures) textures.add(tex);
    for (const tex of textures) tex.dispose();
  };

  return {
    root,
    floorGroups,
    roomMeshes,
    roomEdgeLines,
    exteriorShellGroup,
    elevatorCars,
    shaftMeshes: { east: eastShaft, west: westShaft },
    colliders,
    updateExplode,
    dispose
  };
}
