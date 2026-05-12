import base64
import math
import os
import tempfile
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

import cv2
import numpy as np
from fastapi import FastAPI, File, HTTPException, Query, UploadFile

try:
    from ai_edge_litert.interpreter import Interpreter
except ImportError:
    try:
        from tflite_runtime.interpreter import Interpreter
    except ImportError:
        try:
            import tensorflow as tf

            Interpreter = tf.lite.Interpreter
        except (ImportError, AttributeError) as exc:
            raise RuntimeError(
                "No TFLite interpreter is available. Install ai-edge-litert, "
                "or use a Python environment with tflite_runtime/tensorflow lite support."
            ) from exc


ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
MODEL_PATH = os.path.join(ROOT_DIR, "app", "src", "main", "assets", "yolov8_pose.tflite")
INPUT_SIZE = 256
NUM_KEYPOINTS = 17
NUM_DETECTIONS = 1344
CONF_THRESHOLD = 0.3
KP_THRESHOLD = 0.3

PHASES = [
    ("SETUP", "Setup", "准备站姿"),
    ("ADDRESS", "Address", "瞄准球位"),
    ("TAKEAWAY", "Takeaway", "起杆"),
    ("HALF_BACKSWING", "Half Back", "半程后挥"),
    ("TOP", "Top", "顶点"),
    ("TRANSITION", "Transition", "过渡"),
    ("HALF_DOWNSWING", "Half Down", "半程下挥"),
    ("IMPACT", "Impact", "击球"),
    ("FOLLOW_THROUGH", "Follow", "随挥"),
    ("FINISH", "Finish", "收势"),
]

DEFAULT_POSITIONS = [
    {"phase": "P01", "displayName": "Address", "chineseName": "瞄准站位"},
    {"phase": "P02", "displayName": "Takeaway Start", "chineseName": "起杆初段"},
    {"phase": "P03", "displayName": "Takeaway", "chineseName": "起杆中段"},
    {"phase": "P04", "displayName": "Half Backswing", "chineseName": "半程上杆"},
    {"phase": "P05", "displayName": "Three Quarter Backswing", "chineseName": "四分之三上杆"},
    {"phase": "P06", "displayName": "Top", "chineseName": "上杆顶点"},
    {"phase": "P07", "displayName": "Transition", "chineseName": "转换下杆"},
    {"phase": "P08", "displayName": "Half Downswing", "chineseName": "半程下杆"},
    {"phase": "P09", "displayName": "Pre Impact", "chineseName": "击球前"},
    {"phase": "P10", "displayName": "Impact", "chineseName": "击球瞬间"},
    {"phase": "P11", "displayName": "Release", "chineseName": "释放随挥"},
    {"phase": "P12", "displayName": "Finish", "chineseName": "收势"},
]

PRO_STANDARDS = {
    "Nelly Korda": {
        "xFactor": 50.0,
        "spineTilt": 18.0,
        "armSymmetry": 0.94,
        "headOffset": 0.08,
        "weightBalance": 0.86,
    },
    "Rory McIlroy": {
        "xFactor": 56.0,
        "spineTilt": 17.0,
        "armSymmetry": 0.93,
        "headOffset": 0.07,
        "weightBalance": 0.88,
    },
    "Tiger Woods": {
        "xFactor": 52.0,
        "spineTilt": 16.0,
        "armSymmetry": 0.92,
        "headOffset": 0.06,
        "weightBalance": 0.87,
    },
    "Annika Sorenstam": {
        "xFactor": 48.0,
        "spineTilt": 17.0,
        "armSymmetry": 0.93,
        "headOffset": 0.08,
        "weightBalance": 0.86,
    },
    "Stuart Appleby": {
        "xFactor": 50.0,
        "spineTilt": 18.0,
        "armSymmetry": 0.92,
        "headOffset": 0.08,
        "weightBalance": 0.86,
    },
    "Ernie Els": {
        "xFactor": 49.0,
        "spineTilt": 18.0,
        "armSymmetry": 0.91,
        "headOffset": 0.09,
        "weightBalance": 0.85,
    },
}

PRO_SOURCES = {
    "Nelly Korda": "https://www.pga.com/story/what-golfers-can-learn-from-nelly-kordas-swing",
    "Rory McIlroy": "https://www.golfchannel.com/golf/news/swing-sequence-rory-mcilroy",
    "Tiger Woods": "https://www.golfchannel.com/golf/news/swing-sequence-tiger-woods",
    "Annika Sorenstam": "https://www.oneplanegolfswing.com/golf-instruction/Tour_Pros/Annika_Sorenstam/annika-sorenstam-golf-swing.php",
    "Stuart Appleby": "https://www.oneplanegolfswing.com/golf-instruction/Tour_Pros/Stuart_Appleby/Stuart-Appleby.php",
    "Ernie Els": "https://golftoday.co.uk/swing-easy-hit-hard-ernie-els-swing-sequence/",
}

PRO_SEQUENCE_REFS = {
    "Nelly Korda": {
        "sourceUrl": "https://www.sportphotogallery.com/golf/nelly-korda-usa-six-stage-swing-sequence-collage-44584/",
        "frames": 6,
        "rows": 1,
        "cols": 6,
        "order": [0, 1, 2, 3, 4, 5],
        "phaseSlots": {
            "SETUP": 0,
            "ADDRESS": 0,
            "TAKEAWAY": 1,
            "HALF_BACKSWING": 2,
            "TOP": 2,
            "TRANSITION": 3,
            "HALF_DOWNSWING": 3,
            "IMPACT": 4,
            "FOLLOW_THROUGH": 4,
            "FINISH": 5,
        },
    },
    "Rory McIlroy": {
        "sourceUrl": "https://www.golfmagic.com/instruction/best-tips-and-instruction/rory-mcilroy-swing-sequence/20739",
        "frames": 12,
        "rows": 4,
        "cols": 3,
        "partFiles": ["part_01.png", "part_02.png", "part_03.png", "part_04.png"],
        "partRows": 1,
        "partCols": 3,
        "order": list(range(12)),
        "positionNames": DEFAULT_POSITIONS,
        "phaseSlots": {
            "P01": 0,
            "P02": 1,
            "P03": 2,
            "P04": 3,
            "P05": 4,
            "P06": 5,
            "P07": 6,
            "P08": 7,
            "P09": 8,
            "P10": 9,
            "P11": 10,
            "P12": 11,
        },
    },
    "Tiger Woods": {
        "sourceUrl": "https://www.sportphotogallery.com/golf/spgsstw18b-29475/",
        "frames": 8,
        "rows": 1,
        "cols": 8,
        "order": [0, 1, 2, 3, 4, 5, 6, 7],
        "phaseSlots": {
            "SETUP": 0,
            "ADDRESS": 0,
            "TAKEAWAY": 1,
            "HALF_BACKSWING": 2,
            "TOP": 3,
            "TRANSITION": 4,
            "HALF_DOWNSWING": 5,
            "IMPACT": 6,
            "FOLLOW_THROUGH": 6,
            "FINISH": 7,
        },
    },
    "Annika Sorenstam": {
        "sourceUrl": "https://www.oneplanegolfswing.com/golf-instruction/Tour_Pros/Annika_Sorenstam/annika-sorenstam-golf-swing.php",
        "frames": 8,
        "rows": 1,
        "cols": 8,
        "order": list(range(8)),
        "positionNames": DEFAULT_POSITIONS[:8],
    },
    "Stuart Appleby": {
        "sourceUrl": "https://www.oneplanegolfswing.com/golf-instruction/Tour_Pros/Stuart_Appleby/Stuart-Appleby.php",
        "frames": 8,
        "rows": 1,
        "cols": 8,
        "order": list(range(8)),
        "positionNames": DEFAULT_POSITIONS[:8],
    },
    "Ernie Els": {
        "sourceUrl": "https://golftoday.co.uk/swing-easy-hit-hard-ernie-els-swing-sequence/",
        "frames": 6,
        "rows": 1,
        "cols": 6,
        "order": list(range(6)),
        "positionNames": DEFAULT_POSITIONS[:6],
    },
}

PRO_PHASE_NOTES = {
    "Nelly Korda": {
        "SETUP": "Athletic posture, straight spine, quiet hands.",
        "ADDRESS": "Balanced base with a calm one-piece start feel.",
        "TAKEAWAY": "Club, hands and shoulders stay connected.",
        "HALF_BACKSWING": "Big muscles load the swing without early hand roll.",
        "TOP": "Compact coil, stable center, smooth tempo.",
        "TRANSITION": "Lower body starts first with strong ground use.",
        "HALF_DOWNSWING": "Shaft stays close to the original plane.",
        "IMPACT": "Maintains spine angle and structured arms.",
        "FOLLOW_THROUGH": "Right shoulder works under, body keeps turning.",
        "FINISH": "Balanced finish with full left-side extension.",
    },
    "Rory McIlroy": {
        "SETUP": "Slight knee flex, arms hang naturally under chin.",
        "ADDRESS": "Club shaft points through belt with relaxed posture.",
        "TAKEAWAY": "Club moves away with arms, not a hand flip.",
        "HALF_BACKSWING": "Shoulders, biceps and forearms stay on a parallel plane.",
        "TOP": "Deep hands, right elbow up, left arm across chest.",
        "TRANSITION": "Hands are behind the body, ready to release speed.",
        "HALF_DOWNSWING": "Club approaches from inside and under plane.",
        "IMPACT": "Legs clear and create a whip-like release.",
        "FOLLOW_THROUGH": "Clubhead releases faster than arms and body.",
        "FINISH": "Full hip and shoulder rotation with balance.",
    },
    "Tiger Woods": {
        "SETUP": "Legs, forearms and shoulders parallel to target line.",
        "ADDRESS": "Club points near the belt buckle with quiet structure.",
        "TAKEAWAY": "Wide, efficient start with clubhead in front of body.",
        "HALF_BACKSWING": "Shaft tracks on plane, clubface stays square.",
        "TOP": "Flat lead wrist, stable lower body, powerful coil.",
        "TRANSITION": "Lower body initiates with a controlled squat.",
        "HALF_DOWNSWING": "Hands drop into slot, right arm supports the shaft.",
        "IMPACT": "Compact rotation and strong body-led strike.",
        "FOLLOW_THROUGH": "Chest turns through while arms extend.",
        "FINISH": "Balanced, controlled finish with full rotation.",
    },
    "Annika Sorenstam": {
        "SETUP": "Classic two-plane setup with rhythm and rotation.",
        "ADDRESS": "Balanced address with relaxed arms.",
        "TAKEAWAY": "Smooth takeaway, body and arms stay organized.",
        "HALF_BACKSWING": "Shoulders rotate while posture remains steady.",
        "TOP": "Full coil with controlled tempo.",
        "TRANSITION": "Lower body begins the change of direction.",
        "HALF_DOWNSWING": "Club shallows naturally through sequencing.",
        "IMPACT": "Rotates well through impact with balance.",
    },
    "Stuart Appleby": {
        "SETUP": "Simple athletic setup, built for effortless power.",
        "ADDRESS": "Quiet posture and connected arms.",
        "TAKEAWAY": "One-piece takeaway keeps the club in front.",
        "HALF_BACKSWING": "Compact, efficient rotation.",
        "TOP": "Controlled top position without excess lift.",
        "TRANSITION": "Smooth transition and stable center.",
        "HALF_DOWNSWING": "Hands work down with body rotation.",
        "IMPACT": "Efficient release through a balanced strike.",
    },
    "Ernie Els": {
        "SETUP": "Relaxed arms, steep spine angle, effortless rhythm.",
        "ADDRESS": "Hands hang naturally low from the shoulders.",
        "TAKEAWAY": "Shoulders start the move with calm tempo.",
        "HALF_BACKSWING": "Wrist set builds leverage without rushing.",
        "TOP": "Big shoulder turn with resisting lower body.",
        "TRANSITION": "Lower body leads while arms stay soft.",
    },
}

app = FastAPI(title="Golf Analyzer Backend")


@dataclass
class Keypoint:
    y: float
    x: float
    score: float


@dataclass
class TimelineSample:
    time_ms: float
    motion_score: float
    pose_quality: float
    hand_y: Optional[float]
    shoulder_y: Optional[float]
    hip_y: Optional[float]
    shoulder_angle: Optional[float]
    hip_angle: Optional[float]
    valid: bool


@dataclass
class PickedFrame:
    time_ms: float
    image: np.ndarray
    keypoints: List[Keypoint]
    biomechanics: Dict[str, float]
    score: Dict


class PoseDetector:
    def __init__(self, model_path: str) -> None:
        if not os.path.exists(model_path):
            raise FileNotFoundError(f"Model not found: {model_path}")
        self.interpreter = Interpreter(model_path=model_path, num_threads=4)
        self.interpreter.allocate_tensors()
        self.input_index = self.interpreter.get_input_details()[0]["index"]
        self.output_index = self.interpreter.get_output_details()[0]["index"]

    def detect(self, bgr_image: np.ndarray) -> List[Keypoint]:
        resized = cv2.resize(bgr_image, (INPUT_SIZE, INPUT_SIZE), interpolation=cv2.INTER_LINEAR)
        rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB)
        input_data = (rgb.astype(np.float32) / 255.0)[None, ...]
        self.interpreter.set_tensor(self.input_index, input_data)
        self.interpreter.invoke()
        output = self.interpreter.get_tensor(self.output_index)[0]
        return self._parse(output)

    def _parse(self, output: np.ndarray) -> List[Keypoint]:
        best_conf = CONF_THRESHOLD
        best_index = -1
        for i in range(NUM_DETECTIONS):
            conf = float(output[4][i])
            if conf > best_conf:
                best_conf = conf
                best_index = i
        if best_index == -1:
            return []

        keypoints = []
        for k in range(NUM_KEYPOINTS):
            base = 5 + k * 3
            kp_x = float(output[base][best_index] / INPUT_SIZE)
            kp_y = float(output[base + 1][best_index] / INPUT_SIZE)
            kp_score = float(output[base + 2][best_index])
            keypoints.append(
                Keypoint(
                    y=max(0.0, min(1.0, kp_y)),
                    x=max(0.0, min(1.0, kp_x)),
                    score=kp_score if kp_score > KP_THRESHOLD else 0.0,
                )
            )
        return keypoints


def analyze_biomechanics(kps: List[Keypoint], img_w: int, img_h: int) -> Dict[str, float]:
    def px(i: int) -> Tuple[float, float]:
        return kps[i].x * img_w, kps[i].y * img_h

    lsx, lsy = px(5)
    rsx, rsy = px(6)
    lhx, lhy = px(11)
    rhx, rhy = px(12)
    lwx, _ = px(9)
    rwx, _ = px(10)
    nx, _ = px(0)
    lax, _ = px(15)
    rax, _ = px(16)

    shoulder_angle = math.degrees(math.atan2(rsy - lsy, rsx - lsx))
    hip_angle = math.degrees(math.atan2(rhy - lhy, rhx - lhx))
    x_factor = abs(shoulder_angle - hip_angle)

    hip_mid_x = (lhx + rhx) / 2.0
    hip_mid_y = (lhy + rhy) / 2.0
    sh_mid_x = (lsx + rsx) / 2.0
    sh_mid_y = (lsy + rsy) / 2.0
    spine_tilt = abs(math.degrees(math.atan2(sh_mid_x - hip_mid_x, -(sh_mid_y - hip_mid_y))))

    l_arm = abs(lsx - lwx)
    r_arm = abs(rsx - rwx)
    arm_symmetry = 1.0 - abs(l_arm - r_arm) / (max(l_arm, r_arm) + 1e-6)
    head_offset = abs(nx - sh_mid_x) / (abs(rsx - lsx) + 1e-6)

    left_dist = abs(lax - hip_mid_x)
    right_dist = abs(rax - hip_mid_x)
    weight_balance = 1.0 - abs(left_dist - right_dist) / (left_dist + right_dist + 1e-6)

    return {
        "xFactor": float(x_factor),
        "shoulderAngle": float(shoulder_angle),
        "hipAngle": float(hip_angle),
        "spineTilt": float(spine_tilt),
        "armSymmetry": float(arm_symmetry),
        "headOffset": float(head_offset),
        "weightBalance": float(weight_balance),
        "xfStretch": 0.0,
    }


def score_metric(value: float, low: float, high: float) -> float:
    if low <= value <= high:
        return 100.0
    distance = min(abs(value - low), abs(value - high))
    span = max(high - low, 1.0)
    return max(0.0, 100.0 - (distance / span) * 60.0)


def compute_score(bio: Dict[str, float]) -> Dict:
    standards = {
        "xFactor": (45.0, 60.0, 0.30),
        "spineTilt": (14.0, 22.0, 0.15),
        "armSymmetry": (0.85, 1.0, 0.15),
        "headOffset": (0.0, 0.15, 0.20),
        "weightBalance": (0.7, 1.0, 0.20),
    }
    details: Dict[str, float] = {}
    total = 0.0
    for key, (low, high, weight) in standards.items():
        metric_score = score_metric(float(bio.get(key, 0.0)), low, high)
        details[key] = metric_score
        total += metric_score * weight

    if total >= 85:
        grade = "PRO"
    elif total >= 70:
        grade = "ADVANCED"
    elif total >= 55:
        grade = "INTER"
    else:
        grade = "BEGINNER"

    tips = []
    if bio["xFactor"] < 35:
        tips.append(f"X-Factor 偏低({bio['xFactor']:.0f}°)，增加髋肩分离与上杆蓄力。")
    elif bio["xFactor"] > 65:
        tips.append(f"X-Factor 偏高({bio['xFactor']:.0f}°)，注意腰部负担。")
    else:
        tips.append(f"X-Factor 良好({bio['xFactor']:.0f}°)。")
    if bio["spineTilt"] < 12:
        tips.append("脊柱角度偏直，准备位可适当增加前倾。")
    if bio["spineTilt"] > 25:
        tips.append("脊柱倾斜过大，保持稳定但不要塌腰。")
    if bio["headOffset"] > 0.2:
        tips.append("头部偏移偏大，击球区尽量保持视线和头部稳定。")
    if bio["armSymmetry"] < 0.8:
        tips.append("双臂对称性不足，检查握杆和手臂连接感。")
    if bio["weightBalance"] < 0.6:
        tips.append("重心平衡不足，关注站距和转移节奏。")

    return {"total": float(total), "grade": grade, "details": details, "tips": tips}


def compare_with_pro(bio: Dict[str, float], pro: str) -> Dict:
    standard = PRO_STANDARDS.get(pro, PRO_STANDARDS["Rory McIlroy"])
    deltas = {key: float(bio.get(key, 0.0) - target) for key, target in standard.items()}

    # Keep one noisy metric from collapsing the whole comparison to 0.
    tolerances = {
        "xFactor": 28.0,
        "spineTilt": 22.0,
        "armSymmetry": 0.45,
        "headOffset": 0.55,
        "weightBalance": 0.50,
    }
    weights = {
        "xFactor": 0.28,
        "spineTilt": 0.20,
        "armSymmetry": 0.18,
        "headOffset": 0.17,
        "weightBalance": 0.17,
    }
    similarity = 0.0
    for key, tolerance in tolerances.items():
        penalty = min(abs(deltas[key]) / tolerance, 1.0)
        metric_score = (1.0 - penalty) * 100.0
        similarity += metric_score * weights[key]
    similarity = max(5.0, min(100.0, similarity))

    advice = []
    if deltas["xFactor"] < -8:
        advice.append(f"相比 {pro}，髋肩分离偏少，顶点前可让肩膀继续完成转动。")
    elif deltas["xFactor"] > 8:
        advice.append(f"相比 {pro}，髋肩分离偏大，保持稳定同时减少腰部代偿。")
    if deltas["headOffset"] > 0.08:
        advice.append(f"相比 {pro}，头部横向移动偏多，击球前保持胸椎转动而不是侧移。")
    if deltas["armSymmetry"] < -0.08:
        advice.append(f"相比 {pro}，手臂结构松散，试着保持双臂和胸口连接。")
    if deltas["weightBalance"] < -0.12:
        advice.append(f"相比 {pro}，重心控制偏弱，先放慢节奏练习压力转移。")
    if not advice:
        advice.append(f"与 {pro} 的关键指标接近，继续保持节奏和稳定性。")

    return {"player": pro, "score": float(similarity), "deltas": deltas, "advice": advice}


def pose_quality(keypoints: List[Keypoint]) -> float:
    scores = [kp.score for kp in keypoints if kp.score > 0.1]
    return float(sum(scores) / len(scores)) if scores else 0.0


def angle_deg(a: Keypoint, b: Keypoint) -> float:
    return float(math.degrees(math.atan2(b.y - a.y, b.x - a.x)))


def extract_features(keypoints: List[Keypoint]) -> Tuple[Optional[float], Optional[float], Optional[float], Optional[float], Optional[float]]:
    def kp_at(index: int) -> Optional[Keypoint]:
        kp = keypoints[index] if index < len(keypoints) else None
        return kp if kp and kp.score > 0.1 else None

    ls, rs = kp_at(5), kp_at(6)
    lw, rw = kp_at(9), kp_at(10)
    lh, rh = kp_at(11), kp_at(12)

    def avg_y(a: Optional[Keypoint], b: Optional[Keypoint]) -> Optional[float]:
        if a and b:
            return (a.y + b.y) / 2.0
        if a:
            return a.y
        if b:
            return b.y
        return None

    hand_y = avg_y(lw, rw)
    shoulder_y = avg_y(ls, rs)
    hip_y = avg_y(lh, rh)
    shoulder_angle = angle_deg(ls, rs) if ls and rs else None
    hip_angle = angle_deg(lh, rh) if lh and rh else None
    return hand_y, shoulder_y, hip_y, shoulder_angle, hip_angle


def scan_timeline(capture: cv2.VideoCapture, detector: PoseDetector, duration_ms: float, step_ms: float = 80.0) -> List[TimelineSample]:
    samples: List[TimelineSample] = []
    previous_gray = None
    t = 0.0
    while t <= duration_ms:
        capture.set(cv2.CAP_PROP_POS_MSEC, t)
        ok, frame = capture.read()
        if not ok:
            t += step_ms
            continue
        small = cv2.resize(frame, (192, 108), interpolation=cv2.INTER_LINEAR)
        gray = cv2.cvtColor(small, cv2.COLOR_BGR2GRAY)
        motion = 0.0 if previous_gray is None else float(np.mean(np.abs(gray.astype(np.float32) - previous_gray.astype(np.float32))))
        previous_gray = gray
        keypoints = detector.detect(small)
        hand_y, shoulder_y, hip_y, shoulder_angle, hip_angle = extract_features(keypoints)
        samples.append(
            TimelineSample(
                time_ms=t,
                motion_score=motion,
                pose_quality=pose_quality(keypoints),
                hand_y=hand_y,
                shoulder_y=shoulder_y,
                hip_y=hip_y,
                shoulder_angle=shoulder_angle,
                hip_angle=hip_angle,
                valid=bool(keypoints),
            )
        )
        t += step_ms
    return samples


def smooth_timeline(samples: List[TimelineSample], radius: int = 2) -> List[TimelineSample]:
    if not samples:
        return []

    def smooth(values: List[Optional[float]]) -> List[Optional[float]]:
        result = []
        for i in range(len(values)):
            window = [v for v in values[max(0, i - radius): min(len(values), i + radius + 1)] if v is not None]
            result.append(float(sum(window) / len(window)) if window else None)
        return result

    motion = smooth([s.motion_score for s in samples])
    quality = smooth([s.pose_quality for s in samples])
    hand_y = smooth([s.hand_y for s in samples])
    shoulder_y = smooth([s.shoulder_y for s in samples])
    hip_y = smooth([s.hip_y for s in samples])
    shoulder_angle = smooth([s.shoulder_angle for s in samples])
    hip_angle = smooth([s.hip_angle for s in samples])
    return [
        TimelineSample(
            time_ms=samples[i].time_ms,
            motion_score=motion[i] or samples[i].motion_score,
            pose_quality=quality[i] or samples[i].pose_quality,
            hand_y=hand_y[i],
            shoulder_y=shoulder_y[i],
            hip_y=hip_y[i],
            shoulder_angle=shoulder_angle[i],
            hip_angle=hip_angle[i],
            valid=samples[i].valid,
        )
        for i in range(len(samples))
    ]


def detect_window(samples: List[TimelineSample]) -> Tuple[float, float]:
    valid = [s for s in samples if s.valid]
    if len(valid) < 5:
        return samples[0].time_ms, samples[-1].time_ms
    threshold = float(np.percentile([s.motion_score for s in valid], 70))
    best_start, best_end, best_len = 0, len(samples) - 1, -1
    cur_start = -1
    for i, sample in enumerate(samples):
        active = sample.valid and sample.motion_score >= threshold
        if active and cur_start == -1:
            cur_start = i
        elif not active and cur_start != -1:
            length = i - cur_start
            if length > best_len:
                best_start, best_end, best_len = cur_start, i - 1, length
            cur_start = -1
    if cur_start != -1 and len(samples) - cur_start > best_len:
        best_start, best_end = cur_start, len(samples) - 1
    start = max(0, best_start - 2)
    end = min(len(samples) - 1, best_end + 2)
    return samples[start].time_ms, samples[end].time_ms


def build_phase_times(samples: List[TimelineSample], duration_ms: float) -> List[float]:
    window_start, window_end = detect_window(samples)
    swing_samples = [s for s in samples if window_start <= s.time_ms <= window_end and s.valid]
    if not swing_samples:
        return [duration_ms * (i + 1) / (len(PHASES) + 1) for i in range(len(PHASES))]

    pre_samples = [s for s in samples if s.time_ms < window_start and s.valid]
    address = min(pre_samples, key=lambda s: s.motion_score - s.pose_quality * 0.2) if pre_samples else swing_samples[0]
    top = min([s for s in swing_samples if s.hand_y is not None], key=lambda s: s.hand_y, default=swing_samples[0])
    post_top = [s for s in swing_samples if s.time_ms >= top.time_ms and s.hand_y is not None]
    if post_top and top.hand_y is not None:
        lowest_y = max(s.hand_y for s in post_top if s.hand_y is not None)
        target_y = top.hand_y + max(1e-6, lowest_y - top.hand_y) * 0.72
        impact = min(post_top, key=lambda s: abs((s.hand_y or target_y) - target_y))
    else:
        impact = swing_samples[-1]
    post_impact = [s for s in samples if s.time_ms > impact.time_ms and s.valid]
    finish = min(post_impact, key=lambda s: s.motion_score - s.pose_quality * 0.3) if post_impact else samples[-1]

    def lerp(a: float, b: float, ratio: float) -> float:
        return max(0.0, min(duration_ms, a + (b - a) * ratio))

    return [
        address.time_ms,
        lerp(address.time_ms, top.time_ms, 0.25),
        lerp(address.time_ms, top.time_ms, 0.55),
        lerp(address.time_ms, top.time_ms, 0.82),
        top.time_ms,
        lerp(top.time_ms, impact.time_ms, 0.16),
        lerp(top.time_ms, impact.time_ms, 0.42),
        impact.time_ms,
        lerp(impact.time_ms, finish.time_ms, 0.28),
        finish.time_ms,
    ]


def build_position_times(samples: List[TimelineSample], duration_ms: float, count: int) -> List[float]:
    if count <= 0:
        return []
    if count == len(PHASES):
        return build_phase_times(samples, duration_ms)
    anchors = build_phase_times(samples, duration_ms)
    if not anchors:
        return [duration_ms * i / max(count - 1, 1) for i in range(count)]

    address = anchors[0]
    top = anchors[4] if len(anchors) > 4 else duration_ms * 0.45
    impact = anchors[7] if len(anchors) > 7 else duration_ms * 0.78
    finish = anchors[-1]

    result = []
    for i in range(count):
        x = i / max(count - 1, 1)
        if x <= 5 / 11:
            t = address + (top - address) * (x / (5 / 11))
        elif x <= 9 / 11:
            t = top + (impact - top) * ((x - (5 / 11)) / (4 / 11))
        else:
            t = impact + (finish - impact) * ((x - (9 / 11)) / (2 / 11))
        result.append(float(max(0.0, min(duration_ms, t))))
    return result


def refine_position_time(samples: List[TimelineSample], phase: str, estimate_ms: float, duration_ms: float) -> float:
    if not samples:
        return estimate_ms

    window = 260.0
    candidates = [
        sample for sample in samples
        if sample.valid and abs(sample.time_ms - estimate_ms) <= window
    ]
    if not candidates:
        return estimate_ms

    if phase == "P06":  # 上杆顶点：手腕最高，图像 y 最小
        with_hands = [sample for sample in candidates if sample.hand_y is not None]
        if with_hands:
            return min(with_hands, key=lambda sample: sample.hand_y or 1.0).time_ms

    if phase == "P10":  # 击球瞬间：下杆后双手最低/最接近球位
        with_hands = [sample for sample in candidates if sample.hand_y is not None]
        if with_hands:
            return max(with_hands, key=lambda sample: sample.hand_y or 0.0).time_ms

    if phase == "P09":  # 击球前：略早于击球最低点
        later = [
            sample for sample in samples
            if sample.valid and sample.hand_y is not None and estimate_ms <= sample.time_ms <= min(duration_ms, estimate_ms + window)
        ]
        if later:
            impact_like = max(later, key=lambda sample: sample.hand_y or 0.0)
            return max(0.0, impact_like.time_ms - 80.0)

    if phase in {"P11", "P12"}:  # 释放/收势：击球后动作逐渐稳定
        later = [
            sample for sample in samples
            if sample.valid and sample.time_ms >= estimate_ms and sample.time_ms <= min(duration_ms, estimate_ms + 420.0)
        ]
        if later:
            return min(later, key=lambda sample: sample.motion_score - sample.pose_quality * 0.2).time_ms

    return estimate_ms


def pick_frame(capture: cv2.VideoCapture, detector: PoseDetector, target_ms: float, duration_ms: float) -> Optional[PickedFrame]:
    best: Optional[PickedFrame] = None
    best_score = -1.0
    for delta in np.arange(-90.0, 91.0, 15.0):
        t = float(max(0.0, min(duration_ms, target_ms + delta)))
        capture.set(cv2.CAP_PROP_POS_MSEC, t)
        ok, frame = capture.read()
        if not ok:
            continue
        keypoints = detector.detect(frame)
        quality = pose_quality(keypoints)
        final_score = quality - 0.15 * abs(t - target_ms) / 120.0
        if keypoints and final_score > best_score:
            bio = analyze_biomechanics(keypoints, frame.shape[1], frame.shape[0])
            score = compute_score(bio)
            best = PickedFrame(t, frame, keypoints, bio, score)
            best_score = final_score
    return best


def encode_jpeg(image: np.ndarray, quality: int = 88) -> str:
    ok, buffer = cv2.imencode(".jpg", image, [int(cv2.IMWRITE_JPEG_QUALITY), quality])
    if not ok:
        raise RuntimeError("Could not encode image")
    return base64.b64encode(buffer).decode("ascii")


def limit_image_size(image: np.ndarray, max_width: int = 900, max_height: int = 900) -> np.ndarray:
    h, w = image.shape[:2]
    if w <= max_width and h <= max_height:
        return image
    scale = min(max_width / max(w, 1), max_height / max(h, 1))
    target = (max(1, int(w * scale)), max(1, int(h * scale)))
    return cv2.resize(image, target, interpolation=cv2.INTER_AREA)


def draw_keypoints(image: np.ndarray, keypoints: List[Keypoint]) -> np.ndarray:
    rendered = image.copy()
    h, w = rendered.shape[:2]
    skeleton = [(5, 6), (5, 7), (7, 9), (6, 8), (8, 10), (5, 11), (6, 12), (11, 12), (11, 13), (13, 15), (12, 14), (14, 16)]
    for a, b in skeleton:
        if keypoints[a].score > 0.1 and keypoints[b].score > 0.1:
            cv2.line(rendered, (int(keypoints[a].x * w), int(keypoints[a].y * h)), (int(keypoints[b].x * w), int(keypoints[b].y * h)), (44, 180, 76), 3)
    for kp in keypoints:
        if kp.score > 0.1:
            cv2.circle(rendered, (int(kp.x * w), int(kp.y * h)), 4, (255, 255, 255), -1)
            cv2.circle(rendered, (int(kp.x * w), int(kp.y * h)), 4, (44, 180, 76), 1)
    return limit_image_size(rendered, max_width=900, max_height=900)


def pro_slug(pro: str) -> str:
    return pro.lower().replace(" ", "_")


def phase_index_for_sequence(phase: str, frames: int) -> int:
    if phase.startswith("P") and phase[1:].isdigit():
        return max(0, min(frames - 1, int(phase[1:]) - 1))
    phase_order = [item[0] for item in PHASES]
    index = phase_order.index(phase) if phase in phase_order else 0
    if frames <= 1:
        return 0
    return int(round(index * (frames - 1) / max(len(phase_order) - 1, 1)))


def trim_blank_edges(image: np.ndarray) -> np.ndarray:
    if image.size == 0:
        return image
    gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY)
    # Remove large white/light margins left by collage layouts.
    mask = gray < 245
    ys, xs = np.where(mask)
    if len(xs) == 0 or len(ys) == 0:
        return image
    x0, x1 = int(xs.min()), int(xs.max()) + 1
    y0, y1 = int(ys.min()), int(ys.max()) + 1
    pad_x = int((x1 - x0) * 0.04)
    pad_y = int((y1 - y0) * 0.04)
    x0 = max(0, x0 - pad_x)
    y0 = max(0, y0 - pad_y)
    x1 = min(image.shape[1], x1 + pad_x)
    y1 = min(image.shape[0], y1 + pad_y)
    if (x1 - x0) < image.shape[1] * 0.25 or (y1 - y0) < image.shape[0] * 0.25:
        return image
    return image[y0:y1, x0:x1]


def crop_sequence_frame(
    sequence: np.ndarray,
    phase: str,
    frames: int,
    rows: int = 1,
    cols: Optional[int] = None,
    order: Optional[List[int]] = None,
    phase_slots: Optional[Dict[str, int]] = None,
) -> np.ndarray:
    h, w = sequence.shape[:2]
    rows = max(1, rows)
    cols = max(1, cols or int(math.ceil(frames / rows)))
    grid_slots = rows * cols
    frames = max(1, min(frames, grid_slots))
    phase_frame_index = phase_slots.get(phase) if phase_slots else None
    if phase_frame_index is None:
        phase_frame_index = phase_index_for_sequence(phase, frames)
    phase_frame_index = max(0, min(frames - 1, int(phase_frame_index)))
    slot_index = (order or list(range(grid_slots)))[phase_frame_index]
    slot_index = max(0, min(grid_slots - 1, slot_index))

    row = slot_index // cols
    col = slot_index % cols
    cell_w = max(1, w // cols)
    cell_h = max(1, h // rows)
    x0 = col * cell_w
    y0 = row * cell_h
    x1 = w if col == cols - 1 else min(w, x0 + cell_w)
    y1 = h if row == rows - 1 else min(h, y0 + cell_h)

    margin_x = int((x1 - x0) * 0.03)
    margin_y = int((y1 - y0) * 0.03)
    x0 = min(max(0, x0 + margin_x), w - 1)
    y0 = min(max(0, y0 + margin_y), h - 1)
    x1 = max(x0 + 1, min(w, x1 - margin_x))
    y1 = max(y0 + 1, min(h, y1 - margin_y))

    crop = trim_blank_edges(sequence[y0:y1, x0:x1])
    if crop.size == 0:
        return sequence
    return limit_image_size(crop, max_width=700, max_height=700)


def read_image_file(path: str) -> Optional[np.ndarray]:
    if not os.path.exists(path):
        return None
    data = np.fromfile(path, dtype=np.uint8)
    image = cv2.imdecode(data, cv2.IMREAD_COLOR)
    return image


def load_part_sequence(base_dir: str, ref: Dict) -> Optional[np.ndarray]:
    part_files = ref.get("partFiles") or []
    if not part_files:
        return None
    part_rows = max(1, int(ref.get("partRows", 1)))
    part_cols = max(1, int(ref.get("partCols", 1)))
    parts = []
    for file_name in part_files:
        image = read_image_file(os.path.join(base_dir, file_name))
        if image is None:
            return None
        cell_w = max(1, image.shape[1] // part_cols)
        cell_h = max(1, image.shape[0] // part_rows)
        for row in range(part_rows):
            for col in range(part_cols):
                x0 = col * cell_w
                y0 = row * cell_h
                x1 = image.shape[1] if col == part_cols - 1 else min(image.shape[1], x0 + cell_w)
                y1 = image.shape[0] if row == part_rows - 1 else min(image.shape[0], y0 + cell_h)
                parts.append(trim_blank_edges(image[y0:y1, x0:x1]))
    return parts


def load_real_pro_reference_image(pro: str, phase: str) -> Optional[str]:
    base_dir = os.path.join(ROOT_DIR, "backend", "assets", "pro_refs", pro_slug(pro))
    for ext in ("jpg", "jpeg", "png"):
        phase_image = read_image_file(os.path.join(base_dir, f"{phase}.{ext}"))
        if phase_image is not None:
            return encode_jpeg(limit_image_size(phase_image, max_width=700, max_height=700), quality=90)

    sequence = None
    ref = PRO_SEQUENCE_REFS.get(pro, {})
    part_sequence = load_part_sequence(base_dir, ref)
    if part_sequence:
        frame_index = phase_index_for_sequence(phase, len(part_sequence))
        return encode_jpeg(limit_image_size(part_sequence[frame_index], max_width=700, max_height=700), quality=90)

    for ext in ("jpg", "jpeg", "png"):
        sequence = read_image_file(os.path.join(base_dir, f"sequence.{ext}"))
        if sequence is not None:
            break
    if sequence is None:
        return None
    crop = crop_sequence_frame(
        sequence=sequence,
        phase=phase,
        frames=int(ref.get("frames", 10)),
        rows=int(ref.get("rows", 1)),
        cols=int(ref.get("cols")) if ref.get("cols") else None,
        order=ref.get("order"),
        phase_slots=ref.get("phaseSlots"),
    )
    return encode_jpeg(crop, quality=90)


def generate_pro_reference_image(pro: str, phase: str, display_name: str) -> str:
    image = np.full((420, 520, 3), (245, 247, 244), dtype=np.uint8)
    cv2.rectangle(image, (0, 0), (520, 56), (35, 105, 55), -1)
    cv2.putText(image, pro, (20, 35), cv2.FONT_HERSHEY_SIMPLEX, 0.78, (255, 255, 255), 2, cv2.LINE_AA)
    cv2.putText(image, display_name, (20, 84), cv2.FONT_HERSHEY_SIMPLEX, 0.62, (50, 70, 55), 2, cv2.LINE_AA)
    cv2.line(image, (72, 330), (456, 330), (86, 125, 71), 3)

    progress = {
        "SETUP": 0.05,
        "ADDRESS": 0.08,
        "TAKEAWAY": 0.20,
        "HALF_BACKSWING": 0.36,
        "TOP": 0.50,
        "TRANSITION": 0.58,
        "HALF_DOWNSWING": 0.70,
        "IMPACT": 0.78,
        "FOLLOW_THROUGH": 0.88,
        "FINISH": 1.0,
    }.get(phase, 0.5)

    hip = np.array([260, 260], dtype=np.float32)
    shoulder = np.array([250 - 26 * progress, 180 + 14 * abs(progress - 0.5)], dtype=np.float32)
    head = shoulder + np.array([-8, -42], dtype=np.float32)
    left_foot = hip + np.array([-70, 74], dtype=np.float32)
    right_foot = hip + np.array([76, 74], dtype=np.float32)

    hand_path = {
        "SETUP": np.array([262, 284], dtype=np.float32),
        "ADDRESS": np.array([258, 282], dtype=np.float32),
        "TAKEAWAY": np.array([208, 250], dtype=np.float32),
        "HALF_BACKSWING": np.array([180, 190], dtype=np.float32),
        "TOP": np.array([206, 118], dtype=np.float32),
        "TRANSITION": np.array([220, 135], dtype=np.float32),
        "HALF_DOWNSWING": np.array([236, 210], dtype=np.float32),
        "IMPACT": np.array([274, 286], dtype=np.float32),
        "FOLLOW_THROUGH": np.array([342, 172], dtype=np.float32),
        "FINISH": np.array([330, 112], dtype=np.float32),
    }
    hands = hand_path.get(phase, np.array([240, 200], dtype=np.float32))
    left_shoulder = shoulder + np.array([-28, 4], dtype=np.float32)
    right_shoulder = shoulder + np.array([34, -2], dtype=np.float32)

    club_angle = -100 + progress * 235
    club_len = 128
    club_rad = math.radians(club_angle)
    club_end = hands + np.array([math.cos(club_rad) * club_len, math.sin(club_rad) * club_len], dtype=np.float32)

    def point(p: np.ndarray) -> Tuple[int, int]:
        return int(p[0]), int(p[1])

    body_color = (36, 49, 41)
    accent = (35, 120, 65)
    cv2.line(image, point(left_foot), point(hip), body_color, 9, cv2.LINE_AA)
    cv2.line(image, point(right_foot), point(hip), body_color, 9, cv2.LINE_AA)
    cv2.line(image, point(hip), point(shoulder), body_color, 10, cv2.LINE_AA)
    cv2.line(image, point(left_shoulder), point(hands), accent, 8, cv2.LINE_AA)
    cv2.line(image, point(right_shoulder), point(hands), accent, 8, cv2.LINE_AA)
    cv2.circle(image, point(head), 24, (65, 79, 68), -1, cv2.LINE_AA)
    cv2.line(image, point(hands), point(club_end), (40, 40, 40), 4, cv2.LINE_AA)
    cv2.circle(image, point(hands), 7, (255, 255, 255), -1, cv2.LINE_AA)
    cv2.circle(image, point(hands), 7, accent, 2, cv2.LINE_AA)
    return encode_jpeg(image, quality=90)


def build_pro_reference(pro: str, phase: str, display_name: str) -> Dict[str, str]:
    ref = PRO_SEQUENCE_REFS.get(pro, {})
    real_image = load_real_pro_reference_image(pro, phase)
    return {
        "player": pro,
        "image": real_image or generate_pro_reference_image(pro, phase, display_name),
        "note": PRO_PHASE_NOTES.get(pro, {}).get(phase, ""),
        "sourceUrl": ref.get("sourceUrl") or PRO_SOURCES.get(pro, ""),
        "mode": "real" if real_image else "fallback",
    }


def build_summary_image(items: List[Dict]) -> str:
    thumbs = []
    for item in items:
        image = item["_image"]
        thumb = cv2.resize(image, (240, 150), interpolation=cv2.INTER_AREA)
        cv2.rectangle(thumb, (0, 0), (240, 28), (0, 0, 0), -1)
        cv2.putText(thumb, item["displayName"], (8, 20), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 1, cv2.LINE_AA)
        thumbs.append(thumb)
    rows = []
    for row_idx in range(0, len(thumbs), 5):
        row = thumbs[row_idx: row_idx + 5]
        if len(row) < 5:
            row.extend([np.zeros_like(thumbs[0]) for _ in range(5 - len(row))])
        rows.append(np.hstack(row))
    return encode_jpeg(np.vstack(rows), quality=90)


def analyze_video(video_path: str, pro: str) -> Dict:
    detector = PoseDetector(MODEL_PATH)
    capture = cv2.VideoCapture(video_path)
    if not capture.isOpened():
        raise HTTPException(status_code=400, detail="Could not open uploaded video")
    fps = capture.get(cv2.CAP_PROP_FPS) or 30.0
    frame_count = capture.get(cv2.CAP_PROP_FRAME_COUNT) or 0.0
    duration_ms = (frame_count / fps) * 1000.0
    if duration_ms <= 0:
        raise HTTPException(status_code=400, detail="Uploaded video has no readable duration")

    timeline = smooth_timeline(scan_timeline(capture, detector, duration_ms, step_ms=40.0))
    if not timeline:
        raise HTTPException(status_code=422, detail="No readable pose frames found")
    ref = PRO_SEQUENCE_REFS.get(pro, {})
    position_count = int(ref.get("frames", len(PHASES)))
    if position_count == len(PHASES) and not ref.get("positionNames"):
        positions = [
            {"phase": phase, "displayName": display, "chineseName": chinese}
            for phase, display, chinese in PHASES
        ]
    else:
        positions = (ref.get("positionNames") or DEFAULT_POSITIONS)[:position_count]
    phase_times = build_position_times(timeline, duration_ms, position_count)

    items = []
    for position, target_ms in zip(positions, phase_times):
        phase_name = position["phase"]
        display_name = position["displayName"]
        chinese_name = position["chineseName"]
        target_ms = refine_position_time(timeline, phase_name, target_ms, duration_ms)
        picked = pick_frame(capture, detector, target_ms, duration_ms)
        if picked is None:
            continue
        rendered = draw_keypoints(picked.image, picked.keypoints)
        comparison = compare_with_pro(picked.biomechanics, pro)
        pro_reference = build_pro_reference(pro, phase_name, display_name)
        item = {
            "phase": phase_name,
            "positionIndex": len(items) + 1,
            "displayName": display_name,
            "chineseName": chinese_name,
            "timestampMs": picked.time_ms,
            "image": encode_jpeg(rendered),
            "biomechanics": picked.biomechanics,
            "score": picked.score,
            "comparison": comparison,
            "proReference": pro_reference,
            "_image": rendered,
        }
        items.append(item)
    capture.release()

    if not items:
        raise HTTPException(status_code=422, detail="Could not detect usable swing positions")

    total_score = float(sum(item["score"]["total"] for item in items) / len(items))
    public_items = []
    for item in items:
        public_item = dict(item)
        public_item.pop("_image", None)
        public_items.append(public_item)
    return {
        "totalScore": total_score,
        "grade": max(items, key=lambda item: item["score"]["total"])["score"]["grade"],
        "pro": pro,
        "summaryImage": build_summary_image(items),
        "poses": public_items,
    }


@app.get("/health")
def health() -> Dict[str, str]:
    return {"status": "ok", "model": MODEL_PATH}


@app.post("/analyze")
async def analyze(
    video: UploadFile = File(...),
    pro: str = Query("Rory McIlroy", enum=list(PRO_STANDARDS.keys())),
) -> Dict:
    suffix = os.path.splitext(video.filename or "")[1] or ".mp4"
    with tempfile.NamedTemporaryFile(delete=False, suffix=suffix) as temp:
        temp.write(await video.read())
        temp_path = temp.name
    try:
        return analyze_video(temp_path, pro)
    finally:
        try:
            os.remove(temp_path)
        except OSError:
            pass
