export type NodeCategory =
  | "ENTRANCE"
  | "SERVICE"
  | "CLINIC"
  | "EXAM"
  | "LAB"
  | "PHARMACY"
  | "EMERGENCY"
  | "VERTICAL"
  | "CORRIDOR"
  | "AMENITY";

export type AmenityKind = "RESTROOM" | "WATER" | "PRINTER" | "WHEELCHAIR";
export type ClinicalRuleType = "FASTING_FIRST" | "BLADDER_FILL" | "CONTRAST_AFTER_BLOOD";

export type HospitalWing = "OUTPATIENT_EAST" | "EMERGENCY_NORTH" | "SURGICAL_WEST" | "ATRIUM";

export interface NavNode {
  id: string;
  name: string;
  shortName: string;
  floor: number; // -1 = B1, 1..8 = F1..F8
  wing: HospitalWing;
  category: NodeCategory;
  amenityKind?: AmenityKind;
  clinicalRule?: ClinicalRuleType;
  clinicalRuleLabel?: string;
  // Local building coordinates in meters: X = West(-42) .. East(+42), Z = North(-28) .. South(+28)
  x: number;
  z: number;
  // Size hint for 3D room block rendering (width X, depth Z)
  w?: number;
  d?: number;
  color?: string;
  // Simulation defaults
  defaultQueue?: number;
  serviceMinutes?: number;
  prepNote?: string;
  fastingRequired?: boolean;
  priorityStage?: number; // 0=start, 1=register, 2=fasting_lab, 3=clinic, 4=exam, 5=pharmacy
  publicSourceNote?: string;
  roomNo?: string;
  beaconId?: string;
  examOrderCode?: string;
  capacity?: number;
  staffSlots?: number;
}

export interface NavEdge {
  from: string;
  to: string;
  distance: number; // meters
  type: "WALK" | "ELEVATOR" | "ESCALATOR";
  accessible: boolean;
  baseWaitMinutes?: number;
}

export interface FloorDef {
  floor: number;
  label: string;
  shortLabel: string;
  heightMeters: number;
  summary: string;
  wings: HospitalWing[];
}

export interface ProvenanceSourceLink {
  label: string;
  url: string;
}

export interface ProvenanceSection {
  id: string;
  title: string;
  kind: "OFFICIAL" | "SIMULATED";
  summary: string;
  bullets: string[];
  sources?: ProvenanceSourceLink[];
}

export const HOSPITAL_META = {
  name: "东软云医院 · 智慧门诊楼（B1–8F 空间数字孪生）",
  shortName: "东软云医院 · 智慧门诊楼",
  address: "北京市东城区帅府园一号（东邻东单北大街、西邻校尉胡同、北邻煤渣胡同）",
  builtInfo:
    "2008年10月奠基、2012年10月建成启用，总建筑面积约22万㎡；共14层（地下3层、地上11层，东侧门诊部/北侧急诊楼/西侧手术科室楼），本3D模型重点建模 B1–8F 核心门急诊及医技层并呈现 11F 冠顶轮廓",
  sensorArchitecture:
    "BLE 5.0 蓝牙信标 + Wi-Fi 指纹 + 手机 IMU 惯导（PDR）+ 气压计定层（无 GPS/北斗依赖）",
  sourceNote:
    "建筑概况、三翼方位与周边道路、垂直交通与大厅设施及主要楼层科室分布均严格依据北京协和医院官网及公开媒体报道建模；室内 CAD 米级坐标、房间号（公开披露者除外）、BLE 5.0 信标编号及实时人流排队数据为仿真值。"
};

export const DATA_PROVENANCE_SECTIONS: ProvenanceSection[] = [
  {
    id: "building_overview",
    title: "1. 建筑概况与层高结构",
    kind: "OFFICIAL",
    summary: "依据北京协和医院官网公开工程档案建模。",
    bullets: [
      "2008 年 10 月奠基、2012 年 10 月建成启用，总建筑面积约 22 万㎡。",
      "建筑总计 14 层（地下 3 层 B1–B3、地上 11 层 1F–11F），外观为灰黑色现代建筑风格。",
      "3D 模型重点精建核心门急诊及医技层 B1–8F，并在东翼顶部保留 9F–11F 退台冠顶轮廓。"
    ],
    sources: [
      { label: "北京协和医院官网 · 新门急诊楼工程概况 (detail/21130)", url: "https://www.pumch.cn/detail/21130.html" },
      { label: "北京协和医院官网 · 新门诊楼启用报道 (detail/16745)", url: "https://www.pumch.cn/detail/16745.html" }
    ]
  },
  {
    id: "wings_and_roads",
    title: "2. 三翼方位与周边道路",
    kind: "OFFICIAL",
    summary: "严格遵循东单院区真实地理朝向与周边路网。",
    bullets: [
      "坐落于北京协和医院东单院区北侧，东邻东单北大街、西邻校尉胡同、北邻煤渣胡同。",
      "建筑呈三翼布局：东侧为门诊部、北侧为急诊楼、西侧为手术科室楼。",
      "南侧毗邻“灰墙碧瓦”的协和老楼历史建筑群，3D 场景南侧保留老楼轮廓以建立方位锚点。"
    ],
    sources: [
      { label: "北京协和医院官网 · 新门诊楼导医指南 (detail/7136)", url: "https://www.pumch.cn/detail/7136.html" },
      { label: "北京协和医院官网 · 院区规划介绍 (detail/16745)", url: "https://www.pumch.cn/detail/16745.html" },
      { label: "光明日报/文摘报 · 协和新门急诊楼报道 (2012-07-21)", url: "https://epaper.gmw.cn/wzb/html/2012-07/21/nw.D110000wzb_20120721_1-07.htm" }
    ]
  },
  {
    id: "vertical_and_lobby",
    title: "3. 垂直交通与大厅公共设施",
    kind: "OFFICIAL",
    summary: "还原大厅通柜、自助机与跨层立体交通体系。",
    bullets: [
      "门诊大厅配备电梯 27 部，B1–8F 贯通设置自动扶梯；B2–B3 为地下车库（提供 1300 余个车位）。",
      "一层门诊主大厅设 21 个通柜服务窗口，各楼层共布设 58 台医疗服务自助机。"
    ],
    sources: [
      { label: "北京协和医院官网 · 设施配置数据 (detail/16745)", url: "https://www.pumch.cn/detail/16745.html" },
      { label: "北京协和医院官网 · 门诊服务指南 (detail/7136)", url: "https://www.pumch.cn/detail/7136.html" }
    ]
  },
  {
    id: "floor_departments",
    title: "4. 核心楼层科室分布对照",
    kind: "OFFICIAL",
    summary: "各核心就诊层科室均按官网原文校准：",
    bullets: [
      "B1：放射科（CT 检查区、X 线检查区、MRI 检查区、介入及血管造影区）及 B2–B3 地下车库通道。",
      "1F：门诊主大厅（21 个通柜窗口、58 台自助机阵列、综合服务台）、检查集中预约中心、门诊药房、外科门诊、北侧急诊科入口。",
      "2F：内科检查区（心电图、心脏超声、动态心电监测、平板运动试验、血细胞、肺功能、血气 7 项检查）、抽血室、心内科门诊、2246 PICC 治疗室。",
      "4F：卫干门诊 / 儿科与专病诊区。",
      "5F：内镜中心（胃镜/肠镜/支气管镜等整合）、皮肤科门诊（诊疗与激光一体）。",
      "8F：特需专家门诊。"
    ],
    sources: [
      { label: "北京协和医院官网 · 楼层科室索引 (detail/7136)", url: "https://www.pumch.cn/detail/7136.html" },
      { label: "北京协和医院官网 · 新门急诊楼科室布局 (detail/16745)", url: "https://www.pumch.cn/detail/16745.html" }
    ]
  },
  {
    id: "simulation_boundary",
    title: "5. 仿真补全参数与边界声明",
    kind: "SIMULATED",
    summary: "为实现院内无 GPS 导航与数字孪生实时推演，以下参数为仿真生成值，不代表真实实时院务数据：",
    bullets: [
      "室内 CAD 米级精确坐标（X/Z 坐标系）、门洞尺寸与家具低模排布。",
      "除公开披露房号（如 2F 2246 PICC 治疗室）外，其余诊室房间号与检查申请单号（EX-*）。",
      "BLE 5.0 蓝牙信标编号（IB-*）、RSSI 信号衰减及 IMU/气压计定层误差仿真（±1.2m）。",
      "76+ 名全院在途患者/医护实时位置光点、排队人数、等待时长及 AI 削峰分流仿真指标。"
    ]
  }
];

export const FLOOR_DEFS: FloorDef[] = [
  {
    floor: -1,
    label: "B1 负一层 · 放射科影像中心与地下车库通道",
    shortLabel: "B1",
    heightMeters: 4.5,
    summary: "放射科（CT / X线 / MRI / 介入血管造影）、B2–B3 地下车库通道（1300余车位）",
    wings: ["OUTPATIENT_EAST", "SURGICAL_WEST", "ATRIUM"]
  },
  {
    floor: 1,
    label: "1F 一层 · 门诊主大厅 / 药房 / 外科 / 北侧急诊入口",
    shortLabel: "1F",
    heightMeters: 5.2,
    summary: "21通柜窗口与58台自助机阵列、检查集中预约中心、门诊药房、外科门诊、急诊科入口",
    wings: ["OUTPATIENT_EAST", "EMERGENCY_NORTH", "SURGICAL_WEST", "ATRIUM"]
  },
  {
    floor: 2,
    label: "2F 二层 · 内科检查区(7项) / 抽血室 / 心内科 / 2246 PICC",
    shortLabel: "2F",
    heightMeters: 4.2,
    summary: "内科检查区（心电图/心脏超声/动态心电/平板运动/血细胞/肺功能/血气）、抽血室、心内科、2246室",
    wings: ["OUTPATIENT_EAST", "EMERGENCY_NORTH", "SURGICAL_WEST", "ATRIUM"]
  },
  {
    floor: 3,
    label: "3F 三层 · 内科综合诊区 / 超声检查区",
    shortLabel: "3F",
    heightMeters: 4.2,
    summary: "呼吸/消化/内分泌内科诊区、超声检查区",
    wings: ["OUTPATIENT_EAST", "SURGICAL_WEST", "ATRIUM"]
  },
  {
    floor: 4,
    label: "4F 四层 · 卫干门诊 / 儿科与专病诊区",
    shortLabel: "4F",
    heightMeters: 4.2,
    summary: "卫干门诊、儿科门诊与专病诊区",
    wings: ["OUTPATIENT_EAST", "SURGICAL_WEST", "ATRIUM"]
  },
  {
    floor: 5,
    label: "5F 五层 · 内镜中心 / 皮肤科门诊（诊疗与激光一体）",
    shortLabel: "5F",
    heightMeters: 4.2,
    summary: "内镜中心（胃镜/肠镜/支气管镜整合）、皮肤科门诊与激光治疗",
    wings: ["OUTPATIENT_EAST", "SURGICAL_WEST", "ATRIUM"]
  },
  {
    floor: 6,
    label: "6F 六层 · 神经内科 / 风湿免疫门诊",
    shortLabel: "6F",
    heightMeters: 4.2,
    summary: "神经内科、风湿免疫临床专科门诊",
    wings: ["OUTPATIENT_EAST", "ATRIUM"]
  },
  {
    floor: 7,
    label: "7F 七层 · 中医科门诊",
    shortLabel: "7F",
    heightMeters: 4.2,
    summary: "中医科门诊、针灸推拿理疗",
    wings: ["OUTPATIENT_EAST", "ATRIUM"]
  },
  {
    floor: 8,
    label: "8F 八层 · 特需专家门诊",
    shortLabel: "8F",
    heightMeters: 4.4,
    summary: "特需专家门诊（顶部衔接 9F–11F 建筑冠顶轮廓）",
    wings: ["OUTPATIENT_EAST", "ATRIUM"]
  }
];

export function floorElevation(floor: number, explodeFactor = 1): number {
  const idx = floor === -1 ? 0 : floor; // -1 -> 0, 1 -> 1, ... 8 -> 8
  const baseStep = 4.6;
  return (idx - 1) * baseStep * explodeFactor;
}

/**
 * Continuous floor elevation for smooth vertical movement (elevators / escalators)
 * bridging the B1(-1) -> 1F(+1) numbering gap seamlessly.
 */
export function interpolateFloorElevation(floor: number, explodeFactor = 1): number {
  const baseStep = 4.6;
  const idx = floor < 1 ? (floor + 1) * 0.5 : floor; // -1 -> 0, 0 -> 0.5, 1 -> 1, 2 -> 2...
  return (idx - 1) * baseStep * explodeFactor;
}

const RAW_NODES: NavNode[] = [
  // === B1 ===
  { id: "b1_atrium", name: "B1 中庭连接厅", shortName: "B1中庭", floor: -1, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 4 },
  { id: "b1_elev_e", name: "B1 东侧主电梯厅(27部梯组)", shortName: "东电梯", floor: -1, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "b1_elev_w", name: "B1 西侧手术医技电梯厅", shortName: "西电梯", floor: -1, wing: "SURGICAL_WEST", category: "VERTICAL", x: -15, z: 4, w: 6, d: 6 },
  { id: "b1_esc", name: "B1 中庭自动扶梯", shortName: "扶梯", floor: -1, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  {
    id: "b1_radiology",
    name: "放射科（CT / X线 / MRI / 介入血管造影区）",
    shortName: "放射科/CT",
    floor: -1,
    wing: "SURGICAL_WEST",
    category: "EXAM",
    x: -28,
    z: -4,
    w: 18,
    d: 16,
    defaultQueue: 11,
    serviceMinutes: 4,
    clinicalRule: "CONTRAST_AFTER_BLOOD",
    clinicalRuleLabel: "避开造影互斥",
    prepNote: "含 CT、X线、MRI 与介入血管造影区；增强造影需排在空腹抽血后",
    priorityStage: 4,
    publicSourceNote: "官方公开：B1 设放射科（CT/X线/MRI/介入及血管造影区）"
  },
  { id: "b1_restroom", name: "B1 无障碍卫生间", shortName: "B1卫生间", floor: -1, wing: "ATRIUM", category: "AMENITY", amenityKind: "RESTROOM", x: 6, z: 14, w: 4, d: 4 },
  {
    id: "b1_parking",
    name: "B2–B3 地下车库及地铁通道口（1300余车位）",
    shortName: "地下车库口",
    floor: -1,
    wing: "OUTPATIENT_EAST",
    category: "ENTRANCE",
    x: 28,
    z: 14,
    w: 15,
    d: 10,
    defaultQueue: 0,
    serviceMinutes: 0,
    priorityStage: 0,
    publicSourceNote: "官方公开：B2–B3 为地下车库，设 1300 余车位"
  },

  // === 1F ===
  {
    id: "f1_entrance",
    name: "门诊楼东大门主入口（东单北大街侧）",
    shortName: "东门主入口",
    floor: 1,
    wing: "OUTPATIENT_EAST",
    category: "ENTRANCE",
    x: 36,
    z: 17,
    w: 10,
    d: 7,
    defaultQueue: 0,
    serviceMinutes: 0,
    priorityStage: 0,
    publicSourceNote: "官方公开：东邻东单北大街，东侧为门诊部"
  },
  { id: "f1_atrium", name: "1F 门诊阳光中庭大厅", shortName: "1F中庭", floor: 1, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f1_elev_e", name: "1F 东侧主电梯厅(27部梯组)", shortName: "东电梯", floor: 1, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f1_elev_w", name: "1F 西侧手术医技电梯厅", shortName: "西电梯", floor: 1, wing: "SURGICAL_WEST", category: "VERTICAL", x: -15, z: 4, w: 6, d: 6 },
  { id: "f1_esc", name: "1F 中庭自动扶梯", shortName: "扶梯", floor: 1, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  {
    id: "f1_register",
    name: "门诊主大厅（21通柜窗口 / 58台自助机 / 综合服务台）",
    shortName: "主大厅/通柜",
    floor: 1,
    wing: "OUTPATIENT_EAST",
    category: "SERVICE",
    x: 26.5,
    z: 12,
    w: 15,
    d: 10,
    defaultQueue: 9,
    serviceMinutes: 2,
    prepNote: "大厅设 21 个通柜服务窗口、综合服务台及医疗自助机，支持医保电子凭证",
    priorityStage: 1,
    publicSourceNote: "官方公开：大厅 21 个通柜服务窗口，各层共 58 台医疗服务自助机"
  },
  {
    id: "f1_booking",
    name: "检查集中预约中心",
    shortName: "集中预约",
    floor: 1,
    wing: "OUTPATIENT_EAST",
    category: "SERVICE",
    x: 27,
    z: -4,
    w: 15,
    d: 10,
    defaultQueue: 7,
    serviceMinutes: 2,
    prepNote: "放射/超声/内镜等大型检查可在此或 App 集中预约",
    priorityStage: 1,
    publicSourceNote: "官方公开：1F 设检查集中预约中心"
  },
  {
    id: "f1_pharmacy",
    name: "1F 门诊药房",
    shortName: "门诊药房",
    floor: 1,
    wing: "SURGICAL_WEST",
    category: "PHARMACY",
    x: -28,
    z: 13,
    w: 18,
    d: 11,
    defaultQueue: 12,
    serviceMinutes: 1.8,
    prepNote: "缴费完成后按叫号屏指示窗口取药",
    priorityStage: 5,
    publicSourceNote: "官方公开：1F 设门诊药房"
  },
  {
    id: "f1_surgery",
    name: "外科门诊（1F）",
    shortName: "外科门诊",
    floor: 1,
    wing: "OUTPATIENT_EAST",
    category: "CLINIC",
    x: 29,
    z: -16,
    w: 15,
    d: 9,
    defaultQueue: 6,
    serviceMinutes: 5,
    priorityStage: 3,
    publicSourceNote: "官方公开：1F 设外科门诊"
  },
  {
    id: "f1_emergency",
    name: "北侧急诊科入口（煤渣胡同侧）",
    shortName: "急诊科入口",
    floor: 1,
    wing: "EMERGENCY_NORTH",
    category: "EMERGENCY",
    x: -3,
    z: -22,
    w: 22,
    d: 10,
    defaultQueue: 4,
    serviceMinutes: 3,
    prepNote: "胸痛、呼吸困难、卒中等急危重症直走急诊绿色生命通道",
    priorityStage: 3,
    publicSourceNote: "官方公开：北侧为急诊楼，北邻煤渣胡同"
  },
  { id: "f1_restroom", name: "1F 大厅无障碍卫生间", shortName: "1F卫生间", floor: 1, wing: "ATRIUM", category: "AMENITY", amenityKind: "RESTROOM", x: 5.5, z: 15.5, w: 4, d: 4 },
  { id: "f1_water", name: "1F 中庭直饮水与温水点", shortName: "1F饮水处", floor: 1, wing: "ATRIUM", category: "AMENITY", amenityKind: "WATER", x: -5.5, z: 14, w: 3, d: 3 },
  { id: "f1_printer", name: "1F 自助报告与胶片打印机", shortName: "报告打印机", floor: 1, wing: "OUTPATIENT_EAST", category: "AMENITY", amenityKind: "PRINTER", x: 13.0, z: 13.5, w: 3, d: 3 },
  { id: "f1_wheelchair", name: "1F 东门志愿轮椅借用点", shortName: "轮椅借用处", floor: 1, wing: "OUTPATIENT_EAST", category: "AMENITY", amenityKind: "WHEELCHAIR", x: 34.5, z: 19.2, w: 3, d: 3 },

  // === 2F ===
  { id: "f2_atrium", name: "2F 候诊连廊中庭", shortName: "2F中庭", floor: 2, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f2_elev_e", name: "2F 东侧主电梯厅", shortName: "东电梯", floor: 2, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f2_elev_w", name: "2F 西侧医技电梯厅", shortName: "西电梯", floor: 2, wing: "SURGICAL_WEST", category: "VERTICAL", x: -15, z: 4, w: 6, d: 6 },
  { id: "f2_esc", name: "2F 中庭自动扶梯", shortName: "扶梯", floor: 2, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  {
    id: "f2_blood",
    name: "抽血室（2F）",
    shortName: "抽血室",
    floor: 2,
    wing: "SURGICAL_WEST",
    category: "LAB",
    x: -28,
    z: 12,
    w: 18,
    d: 11,
    defaultQueue: 15,
    serviceMinutes: 2,
    fastingRequired: true,
    clinicalRule: "FASTING_FIRST",
    clinicalRuleLabel: "空腹优先",
    prepNote: "空腹采血项目优先完成，避免久等引起低血糖",
    priorityStage: 2,
    publicSourceNote: "官方公开：2F 设抽血室"
  },
  { id: "f2_restroom", name: "2F 无障碍卫生间", shortName: "2F卫生间", floor: 2, wing: "ATRIUM", category: "AMENITY", amenityKind: "RESTROOM", x: 5.5, z: 15.0, w: 4, d: 4 },
  { id: "f2_water", name: "2F 候诊饮水与糖包补给点", shortName: "2F饮水处", floor: 2, wing: "ATRIUM", category: "AMENITY", amenityKind: "WATER", x: -5.5, z: 14, w: 3, d: 3 },
  {
    id: "f2_internal_exam",
    name: "内科检查区（心电图/心脏超声/动态心电/平板运动/血细胞/肺功能/血气 7项）",
    shortName: "内科检查区",
    floor: 2,
    wing: "SURGICAL_WEST",
    category: "EXAM",
    x: -28,
    z: -7,
    w: 18,
    d: 13,
    defaultQueue: 10,
    serviceMinutes: 4,
    prepNote: "整合心电图、心脏超声、动态心电监测、平板运动试验、血细胞、肺功能、血气 7 项检查",
    priorityStage: 4,
    publicSourceNote: "官方公开：2F 内科检查区整合 7 项核心内科检查"
  },
  {
    id: "f2_cardio",
    name: "心内科门诊（2F）",
    shortName: "心内科门诊",
    floor: 2,
    wing: "OUTPATIENT_EAST",
    category: "CLINIC",
    x: 28,
    z: 10,
    w: 16,
    d: 12,
    defaultQueue: 10,
    serviceMinutes: 5,
    priorityStage: 3,
    publicSourceNote: "官方公开：2F 设心内科门诊"
  },
  {
    id: "f2_picc",
    name: "2246 PICC 治疗室（2F）",
    shortName: "2246 PICC",
    floor: 2,
    wing: "OUTPATIENT_EAST",
    category: "SERVICE",
    x: 28,
    z: -9,
    w: 15,
    d: 10,
    defaultQueue: 3,
    serviceMinutes: 8,
    roomNo: "2246",
    priorityStage: 4,
    publicSourceNote: "官方公开：2F 2246 PICC 治疗室"
  },

  // === 3F ===
  { id: "f3_atrium", name: "3F 候诊连廊中庭", shortName: "3F中庭", floor: 3, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f3_elev_e", name: "3F 东侧主电梯厅", shortName: "东电梯", floor: 3, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f3_elev_w", name: "3F 西侧医技电梯厅", shortName: "西电梯", floor: 3, wing: "SURGICAL_WEST", category: "VERTICAL", x: -15, z: 4, w: 6, d: 6 },
  { id: "f3_esc", name: "3F 中庭自动扶梯", shortName: "扶梯", floor: 3, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  { id: "f3_resp", name: "呼吸内科门诊（3F）", shortName: "呼吸内科", floor: 3, wing: "OUTPATIENT_EAST", category: "CLINIC", x: 28, z: 10, w: 15, d: 11, defaultQueue: 8, serviceMinutes: 5, priorityStage: 3 },
  { id: "f3_gastro", name: "消化 / 内分泌内科（3F）", shortName: "消化/内分", floor: 3, wing: "OUTPATIENT_EAST", category: "CLINIC", x: 28, z: -8, w: 15, d: 11, defaultQueue: 7, serviceMinutes: 5, priorityStage: 3 },
  { id: "f3_ultrasound", name: "超声检查区（3F）", shortName: "超声检查", floor: 3, wing: "SURGICAL_WEST", category: "EXAM", x: -28, z: 4, w: 17, d: 14, defaultQueue: 12, serviceMinutes: 4, clinicalRule: "BLADDER_FILL", clinicalRuleLabel: "饮水憋尿穿插", prepNote: "泌尿/盆腔超声需提前饮水憋尿，AI 自动穿插无需空腹项目", priorityStage: 4 },
  { id: "f3_restroom", name: "3F 无障碍卫生间", shortName: "3F卫生间", floor: 3, wing: "ATRIUM", category: "AMENITY", amenityKind: "RESTROOM", x: 5.5, z: 15.0, w: 4, d: 4 },

  // === 4F ===
  { id: "f4_atrium", name: "4F 候诊连廊中庭", shortName: "4F中庭", floor: 4, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f4_elev_e", name: "4F 东侧主电梯厅", shortName: "东电梯", floor: 4, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f4_elev_w", name: "4F 西侧医技电梯厅", shortName: "西电梯", floor: 4, wing: "SURGICAL_WEST", category: "VERTICAL", x: -15, z: 4, w: 6, d: 6 },
  { id: "f4_esc", name: "4F 中庭自动扶梯", shortName: "扶梯", floor: 4, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  {
    id: "f4_pediatrics",
    name: "儿科与专病诊区（4F）",
    shortName: "儿科/专病",
    floor: 4,
    wing: "OUTPATIENT_EAST",
    category: "CLINIC",
    x: 28,
    z: 10,
    w: 16,
    d: 12,
    defaultQueue: 10,
    serviceMinutes: 5,
    priorityStage: 3,
    publicSourceNote: "官方公开：4F 设儿科与专病诊区"
  },
  {
    id: "f4_weigan",
    name: "卫干门诊（4F）",
    shortName: "卫干门诊",
    floor: 4,
    wing: "SURGICAL_WEST",
    category: "CLINIC",
    x: -28,
    z: 6,
    w: 17,
    d: 12,
    defaultQueue: 3,
    serviceMinutes: 8,
    priorityStage: 3,
    publicSourceNote: "官方公开：4F 设卫干门诊"
  },

  // === 5F ===
  { id: "f5_atrium", name: "5F 候诊连廊中庭", shortName: "5F中庭", floor: 5, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f5_elev_e", name: "5F 东侧主电梯厅", shortName: "东电梯", floor: 5, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f5_elev_w", name: "5F 西侧手术医技电梯厅", shortName: "西电梯", floor: 5, wing: "SURGICAL_WEST", category: "VERTICAL", x: -15, z: 4, w: 6, d: 6 },
  { id: "f5_esc", name: "5F 中庭自动扶梯", shortName: "扶梯", floor: 5, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  {
    id: "f5_derm",
    name: "皮肤科门诊（诊疗与激光一体 · 5F）",
    shortName: "皮肤/激光",
    floor: 5,
    wing: "OUTPATIENT_EAST",
    category: "CLINIC",
    x: 28,
    z: 8,
    w: 16,
    d: 14,
    defaultQueue: 8,
    serviceMinutes: 5,
    prepNote: "皮肤科门诊与激光治疗一体化诊区",
    priorityStage: 3,
    publicSourceNote: "官方公开：5F 皮肤科门诊（诊疗与激光一体）"
  },
  {
    id: "f5_endoscopy",
    name: "内镜中心（胃镜 / 肠镜 / 支气管镜整合 · 5F）",
    shortName: "内镜中心",
    floor: 5,
    wing: "SURGICAL_WEST",
    category: "EXAM",
    x: -28,
    z: 6,
    w: 18,
    d: 14,
    defaultQueue: 7,
    serviceMinutes: 6,
    fastingRequired: true,
    clinicalRule: "FASTING_FIRST",
    clinicalRuleLabel: "空腹/禁食优先",
    prepNote: "胃镜/肠镜/支气管镜等整合检查区，请提前完成肠道准备或禁食",
    priorityStage: 4,
    publicSourceNote: "官方公开：5F 设整合式内镜中心（胃镜/肠镜/支气管镜等）"
  },
  { id: "f5_restroom", name: "5F 无障碍卫生间", shortName: "5F卫生间", floor: 5, wing: "ATRIUM", category: "AMENITY", amenityKind: "RESTROOM", x: 5.5, z: 15.0, w: 4, d: 4 },

  // === 6F ===
  { id: "f6_atrium", name: "6F 中庭", shortName: "6F中庭", floor: 6, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f6_elev_e", name: "6F 东侧主电梯厅", shortName: "东电梯", floor: 6, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f6_esc", name: "6F 中庭自动扶梯", shortName: "扶梯", floor: 6, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  { id: "f6_neuro", name: "神经内科 / 风湿免疫门诊（6F）", shortName: "神内/风湿", floor: 6, wing: "OUTPATIENT_EAST", category: "CLINIC", x: 28, z: 8, w: 16, d: 14, defaultQueue: 6, serviceMinutes: 6, priorityStage: 3 },

  // === 7F ===
  { id: "f7_atrium", name: "7F 中庭", shortName: "7F中庭", floor: 7, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f7_elev_e", name: "7F 东侧主电梯厅", shortName: "东电梯", floor: 7, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f7_esc", name: "7F 中庭自动扶梯", shortName: "扶梯", floor: 7, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  { id: "f7_tcm", name: "中医科门诊（7F）", shortName: "中医科", floor: 7, wing: "OUTPATIENT_EAST", category: "CLINIC", x: 28, z: 6, w: 16, d: 14, defaultQueue: 5, serviceMinutes: 6, priorityStage: 3 },

  // === 8F ===
  { id: "f8_atrium", name: "8F 中庭", shortName: "8F中庭", floor: 8, wing: "ATRIUM", category: "CORRIDOR", x: 0, z: 6 },
  { id: "f8_elev_e", name: "8F 东侧主电梯厅", shortName: "东电梯", floor: 8, wing: "OUTPATIENT_EAST", category: "VERTICAL", x: 15, z: 4, w: 6, d: 6 },
  { id: "f8_esc", name: "8F 中庭自动扶梯", shortName: "扶梯", floor: 8, wing: "ATRIUM", category: "VERTICAL", x: 0, z: -6, w: 6, d: 5 },
  {
    id: "f8_vip",
    name: "特需专家门诊（8F）",
    shortName: "特需专家",
    floor: 8,
    wing: "OUTPATIENT_EAST",
    category: "CLINIC",
    x: 28,
    z: 6,
    w: 16,
    d: 14,
    defaultQueue: 2,
    serviceMinutes: 12,
    priorityStage: 3,
    publicSourceNote: "官方公开：8F 设特需专家门诊"
  }
];

export const NAV_NODES: NavNode[] = RAW_NODES.map((n, idx) => {
  const fStr = n.floor === -1 ? "B1" : String(n.floor);
  const autoRoom =
    n.roomNo ||
    (n.id === "f2_picc"
      ? "2246"
      : `${fStr}${String(10 + idx).padStart(2, "0")}`);
  const autoBeacon =
    n.beaconId || `IB-${n.floor === -1 ? "B1" : `F${n.floor}`}-${String(idx + 1).padStart(2, "0")}`;
  const autoOrderCode =
    n.examOrderCode ||
    (["SERVICE", "CLINIC", "LAB", "EXAM", "PHARMACY", "EMERGENCY"].includes(n.category)
      ? `EX-${n.floor === -1 ? "B1" : `F${n.floor}`}-${String(101 + idx)}`
      : undefined);
  const autoCapacity =
    n.capacity ??
    (n.category === "LAB" || n.category === "PHARMACY"
      ? 18
      : n.category === "EXAM" || n.category === "SERVICE"
        ? 14
        : n.category === "CLINIC" || n.category === "EMERGENCY"
          ? 12
          : 0);
  const autoStaff =
    n.staffSlots ??
    (n.category === "CLINIC"
      ? 2
      : n.category === "EXAM" || n.category === "LAB"
        ? 3
        : n.category === "PHARMACY" || n.category === "EMERGENCY"
          ? 3
          : n.category === "SERVICE"
            ? 2
            : 0);
  return {
    ...n,
    roomNo: autoRoom,
    beaconId: autoBeacon,
    examOrderCode: autoOrderCode,
    capacity: autoCapacity,
    staffSlots: autoStaff
  };
});

export const NAV_NODE_MAP: Record<string, NavNode> = Object.fromEntries(NAV_NODES.map((n) => [n.id, n]));

function dist2D(a: string, b: string): number {
  const na = NAV_NODE_MAP[a];
  const nb = NAV_NODE_MAP[b];
  if (!na || !nb) return 20;
  return Math.round(Math.hypot(na.x - nb.x, na.z - nb.z));
}

function walkEdge(from: string, to: string): NavEdge {
  return { from, to, distance: Math.max(6, dist2D(from, to)), type: "WALK", accessible: true };
}

const RAW_EDGES: NavEdge[] = [
  // B1
  walkEdge("b1_atrium", "b1_elev_e"),
  walkEdge("b1_atrium", "b1_elev_w"),
  walkEdge("b1_atrium", "b1_esc"),
  walkEdge("b1_elev_w", "b1_radiology"),
  walkEdge("b1_elev_e", "b1_parking"),
  walkEdge("b1_atrium", "b1_restroom"),

  // 1F
  walkEdge("f1_entrance", "f1_register"),
  walkEdge("f1_register", "f1_elev_e"),
  walkEdge("f1_elev_e", "f1_atrium"),
  walkEdge("f1_elev_w", "f1_atrium"),
  walkEdge("f1_atrium", "f1_esc"),
  walkEdge("f1_elev_e", "f1_booking"),
  walkEdge("f1_booking", "f1_surgery"),
  walkEdge("f1_esc", "f1_emergency"),
  walkEdge("f1_elev_w", "f1_pharmacy"),
  walkEdge("f1_entrance", "f1_atrium"),
  walkEdge("f1_atrium", "f1_restroom"),
  walkEdge("f1_atrium", "f1_water"),
  walkEdge("f1_register", "f1_printer"),
  walkEdge("f1_elev_e", "f1_printer"),
  walkEdge("f1_entrance", "f1_wheelchair"),
  walkEdge("f1_register", "f1_wheelchair"),

  // 2F
  walkEdge("f2_atrium", "f2_elev_e"),
  walkEdge("f2_atrium", "f2_elev_w"),
  walkEdge("f2_atrium", "f2_esc"),
  walkEdge("f2_elev_w", "f2_blood"),
  walkEdge("f2_elev_w", "f2_internal_exam"),
  walkEdge("f2_blood", "f2_internal_exam"),
  walkEdge("f2_elev_e", "f2_cardio"),
  walkEdge("f2_elev_e", "f2_picc"),
  walkEdge("f2_cardio", "f2_picc"),
  walkEdge("f2_atrium", "f2_restroom"),
  walkEdge("f2_atrium", "f2_water"),

  // 3F
  walkEdge("f3_atrium", "f3_elev_e"),
  walkEdge("f3_atrium", "f3_elev_w"),
  walkEdge("f3_atrium", "f3_esc"),
  walkEdge("f3_elev_e", "f3_resp"),
  walkEdge("f3_elev_e", "f3_gastro"),
  walkEdge("f3_elev_w", "f3_ultrasound"),
  walkEdge("f3_resp", "f3_gastro"),
  walkEdge("f3_atrium", "f3_restroom"),

  // 4F
  walkEdge("f4_atrium", "f4_elev_e"),
  walkEdge("f4_atrium", "f4_elev_w"),
  walkEdge("f4_atrium", "f4_esc"),
  walkEdge("f4_elev_e", "f4_pediatrics"),
  walkEdge("f4_elev_w", "f4_weigan"),

  // 5F
  walkEdge("f5_atrium", "f5_elev_e"),
  walkEdge("f5_atrium", "f5_elev_w"),
  walkEdge("f5_atrium", "f5_esc"),
  walkEdge("f5_elev_e", "f5_derm"),
  walkEdge("f5_elev_w", "f5_endoscopy"),
  walkEdge("f5_atrium", "f5_restroom"),

  // 6F-8F
  walkEdge("f6_atrium", "f6_elev_e"),
  walkEdge("f6_atrium", "f6_esc"),
  walkEdge("f6_elev_e", "f6_neuro"),
  walkEdge("f7_atrium", "f7_elev_e"),
  walkEdge("f7_atrium", "f7_esc"),
  walkEdge("f7_elev_e", "f7_tcm"),
  walkEdge("f8_atrium", "f8_elev_e"),
  walkEdge("f8_atrium", "f8_esc"),
  walkEdge("f8_elev_e", "f8_vip")
];

// Vertical shafts: East Elevator (B1-8F), West Elevator (B1-5F), Central Escalators (B1-8F per official docs)
const eastElevFloors = ["b1_elev_e", "f1_elev_e", "f2_elev_e", "f3_elev_e", "f4_elev_e", "f5_elev_e", "f6_elev_e", "f7_elev_e", "f8_elev_e"];
for (let i = 0; i < eastElevFloors.length - 1; i++) {
  RAW_EDGES.push({
    from: eastElevFloors[i],
    to: eastElevFloors[i + 1],
    distance: 4.5,
    type: "ELEVATOR",
    accessible: true,
    baseWaitMinutes: 1.4
  });
}

const westElevFloors = ["b1_elev_w", "f1_elev_w", "f2_elev_w", "f3_elev_w", "f4_elev_w", "f5_elev_w"];
for (let i = 0; i < westElevFloors.length - 1; i++) {
  RAW_EDGES.push({
    from: westElevFloors[i],
    to: westElevFloors[i + 1],
    distance: 4.5,
    type: "ELEVATOR",
    accessible: true,
    baseWaitMinutes: 1.2
  });
}

const escFloors = ["b1_esc", "f1_esc", "f2_esc", "f3_esc", "f4_esc", "f5_esc", "f6_esc", "f7_esc", "f8_esc"];
for (let i = 0; i < escFloors.length - 1; i++) {
  RAW_EDGES.push({
    from: escFloors[i],
    to: escFloors[i + 1],
    distance: 10,
    type: "ESCALATOR",
    accessible: false,
    baseWaitMinutes: 0.2
  });
}

export const NAV_EDGES: NavEdge[] = RAW_EDGES;

export function matchDepartmentToNodeId(name?: string | null): string | null {
  if (!name) return null;
  const text = String(name).trim().toLowerCase();
  if (!text) return null;
  if (text.includes("急诊")) return "f1_emergency";
  // Explicitly keep mental-health / physical-exam / wellness-management clinics
  // away from the cardiology node.
  if (text.includes("心理") || text.includes("体检") || text.includes("健康管理")) return null;
  // Endoscopy must be checked before cardiology (e.g. names containing both).
  if (text.includes("内镜") || text.includes("胃镜") || text.includes("肠镜")) return "f5_endoscopy";
  if (text.includes("呼吸")) return "f3_resp";
  if (text.includes("心内") || text.includes("心血管") || text.includes("心脏")) return "f2_cardio";
  if (text.includes("心电") || text.includes("肺功能")) return "f2_internal_exam";
  if (text.includes("消化") || text.includes("内分泌")) return "f3_gastro";
  if (text.includes("儿科") || text.includes("专病")) return "f4_pediatrics";
  if (text.includes("卫干")) return "f4_weigan";
  if (text.includes("外科")) return "f1_surgery";
  if (text.includes("皮肤") || text.includes("激光")) return "f5_derm";
  if (text.includes("神经") || text.includes("风湿")) return "f6_neuro";
  if (text.includes("中医")) return "f7_tcm";
  if (text.includes("特需")) return "f8_vip";
  return null;
}

export const TASK_PRESET_NODE_IDS = [
  "f1_register",
  "f2_blood",
  "f2_cardio",
  "f2_internal_exam",
  "b1_radiology",
  "f5_endoscopy",
  "f1_pharmacy"
];

export function floorLabel(floor: number): string {
  if (!Number.isFinite(floor)) return "1F";
  if (floor < 0) return `B${Math.abs(floor)}`;
  if (floor === 0) return "1F";
  return `${floor}F`;
}
