import base64
import json
import math
import os
import re
import time
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

import cv2
import numpy as np
from fastapi import FastAPI, File, HTTPException, Query, UploadFile
from pydantic import BaseModel, Field

from backend.app.local_training_advisor import get_local_training_advisor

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


def evenly_spaced_positions(count: int) -> List[Dict[str, str]]:
    if count <= 0:
        return []
    if count >= len(DEFAULT_POSITIONS):
        return [dict(position) for position in DEFAULT_POSITIONS]
    if count == 1:
        return [dict(DEFAULT_POSITIONS[0])]
    indices = [round(i * (len(DEFAULT_POSITIONS) - 1) / (count - 1)) for i in range(count)]
    return [dict(DEFAULT_POSITIONS[index]) for index in indices]


EIGHT_POSITION_SEQUENCE = evenly_spaced_positions(8)
SIX_POSITION_SEQUENCE = evenly_spaced_positions(6)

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
    "Tommy Fleetwood": {
        "xFactor": 50.0,
        "spineTilt": 17.0,
        "armSymmetry": 0.93,
        "headOffset": 0.07,
        "weightBalance": 0.87,
    },
    "Adam Scott": {
        "xFactor": 52.0,
        "spineTilt": 16.0,
        "armSymmetry": 0.94,
        "headOffset": 0.07,
        "weightBalance": 0.88,
    },
    "Justin Rose": {
        "xFactor": 51.0,
        "spineTilt": 17.0,
        "armSymmetry": 0.93,
        "headOffset": 0.08,
        "weightBalance": 0.87,
    },
}

PRO_SOURCES = {
    "Nelly Korda": "https://www.pga.com/story/what-golfers-can-learn-from-nelly-kordas-swing",
    "Rory McIlroy": "https://www.golfchannel.com/golf/news/swing-sequence-rory-mcilroy",
    "Tiger Woods": "https://www.golfchannel.com/golf/news/swing-sequence-tiger-woods",
    "Annika Sorenstam": "https://www.oneplanegolfswing.com/golf-instruction/Tour_Pros/Annika_Sorenstam/annika-sorenstam-golf-swing.php",
    "Stuart Appleby": "https://www.oneplanegolfswing.com/golf-instruction/Tour_Pros/Stuart_Appleby/Stuart-Appleby.php",
    "Ernie Els": "https://golftoday.co.uk/swing-easy-hit-hard-ernie-els-swing-sequence/",
    "Tommy Fleetwood": "https://www.youtube.com/results?search_query=Tommy+Fleetwood+iron+swing+down+the+line+slow+motion",
    "Adam Scott": "https://www.youtube.com/results?search_query=Adam+Scott+iron+swing+down+the+line+slow+motion",
    "Justin Rose": "https://www.fogolf.com/368202/justin-rose-golf-swing-2021-iron-driver-dtl-front-on-slow-motion-240fps-4k/",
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
        "positionNames": EIGHT_POSITION_SEQUENCE,
    },
    "Stuart Appleby": {
        "sourceUrl": "https://www.oneplanegolfswing.com/golf-instruction/Tour_Pros/Stuart_Appleby/Stuart-Appleby.php",
        "frames": 8,
        "rows": 1,
        "cols": 8,
        "order": list(range(8)),
        "positionNames": EIGHT_POSITION_SEQUENCE,
    },
    "Ernie Els": {
        "sourceUrl": "https://golftoday.co.uk/swing-easy-hit-hard-ernie-els-swing-sequence/",
        "frames": 6,
        "rows": 1,
        "cols": 6,
        "order": list(range(6)),
        "positionNames": SIX_POSITION_SEQUENCE,
    },
    "Tommy Fleetwood": {
        "sourceUrl": "https://www.youtube.com/results?search_query=Tommy+Fleetwood+iron+swing+down+the+line+slow+motion",
        "frames": 8,
        "rows": 1,
        "cols": 8,
        "order": list(range(8)),
        "positionNames": EIGHT_POSITION_SEQUENCE,
    },
    "Adam Scott": {
        "sourceUrl": "https://www.youtube.com/results?search_query=Adam+Scott+iron+swing+down+the+line+slow+motion",
        "frames": 8,
        "rows": 1,
        "cols": 8,
        "order": list(range(8)),
        "positionNames": EIGHT_POSITION_SEQUENCE,
    },
    "Justin Rose": {
        "sourceUrl": "https://www.fogolf.com/368202/justin-rose-golf-swing-2021-iron-driver-dtl-front-on-slow-motion-240fps-4k/",
        "frames": 8,
        "rows": 1,
        "cols": 8,
        "order": list(range(8)),
        "positionNames": EIGHT_POSITION_SEQUENCE,
    },
}

REFERENCE_IMPORT_FRAME_COUNT = 8
REFERENCE_IMPORT_POSITIONS = evenly_spaced_positions(REFERENCE_IMPORT_FRAME_COUNT)
REFERENCE_METADATA_FILE = "reference_meta.json"
UPLOADED_VIDEO_DIR = os.path.join(ROOT_DIR, "backend", "assets", "uploaded_videos", "user_swings")
PRO_SOURCE_MEDIA_DIR = "source_media"
UPLOAD_CHUNK_SIZE = 1024 * 1024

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
    "Tommy Fleetwood": {
        "SETUP": "Compact athletic setup with quiet hands and connected arms.",
        "ADDRESS": "Relaxed posture, arms hanging close to the chest line.",
        "TAKEAWAY": "One-piece takeaway keeps the club and torso moving together.",
        "HALF_BACKSWING": "Short, organized arm swing with stable lower body.",
        "TOP": "Compact top position, controlled wrist set, no excess lift.",
        "TRANSITION": "Smooth change of direction with body rotation leading.",
        "HALF_DOWNSWING": "Hands stay in front while the club shallows naturally.",
        "IMPACT": "Rotates through impact with a firm, connected strike.",
    },
    "Adam Scott": {
        "SETUP": "Balanced textbook posture with neutral spine and soft knees.",
        "ADDRESS": "Arms hang naturally, shoulders and feet align cleanly.",
        "TAKEAWAY": "Wide takeaway with strong structure and minimal hand roll.",
        "HALF_BACKSWING": "Shaft tracks on plane with classic body rotation.",
        "TOP": "Full but controlled coil, stable head and centered balance.",
        "TRANSITION": "Lower body starts first while the upper body stays patient.",
        "HALF_DOWNSWING": "Club returns on a clean plane with steady posture.",
        "IMPACT": "Strong extension and rotation through the strike.",
    },
    "Justin Rose": {
        "SETUP": "Simple athletic posture with calm arms and balanced weight.",
        "ADDRESS": "Quiet structure and measured tempo before the takeaway.",
        "TAKEAWAY": "Club stays in front of the body with connected shoulders.",
        "HALF_BACKSWING": "Controlled rotation, hands stay organized near the chest.",
        "TOP": "Efficient top position with a stable center.",
        "TRANSITION": "Sequenced lower-body lead with patient hands.",
        "HALF_DOWNSWING": "Body keeps turning as the hands move down in front.",
        "IMPACT": "Balanced strike with rotation and controlled release.",
    },
}

app = FastAPI(title="Golf Analyzer Backend")


class TrainingAdvicePhase(BaseModel):
    phaseName: str
    displayName: str
    chineseName: str
    score: float = Field(ge=0.0, le=100.0)
    coachTip: Optional[str] = None


class TrainingAdviceExercise(BaseModel):
    title: str
    reason: str
    instructions: str
    durationMinutes: int = Field(ge=1, le=60)


class TrainingAdviceTempo(BaseModel):
    ratio: Optional[float] = None
    score: Optional[float] = Field(default=None, ge=0.0, le=100.0)
    rating: Optional[str] = None
    advice: List[str] = Field(default_factory=list)


class TrainingAdviceRequest(BaseModel):
    sessionScore: float = Field(ge=0.0, le=100.0)
    comparisonPlayer: str = "Rory McIlroy"
    phases: List[TrainingAdvicePhase] = Field(min_length=1, max_length=12)
    exercises: List[TrainingAdviceExercise] = Field(min_length=1, max_length=3)
    tempo: Optional[TrainingAdviceTempo] = None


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


@dataclass(frozen=True)
class LetterboxTransform:
    source_width: int
    source_height: int
    scale: float
    pad_x: float
    pad_y: float


@dataclass(frozen=True)
class SwingAnchors:
    address_ms: float
    top_ms: float
    transition_ms: float
    impact_ms: float
    finish_ms: float
    confidence: float


class PoseDetector:
    def __init__(self, model_path: str) -> None:
        if not os.path.exists(model_path):
            raise FileNotFoundError(f"Model not found: {model_path}")
        self.interpreter = Interpreter(model_path=model_path, num_threads=4)
        self.interpreter.allocate_tensors()
        self.input_index = self.interpreter.get_input_details()[0]["index"]
        self.output_index = self.interpreter.get_output_details()[0]["index"]

    def detect(self, bgr_image: np.ndarray) -> List[Keypoint]:
        model_image, transform = letterbox_for_pose(bgr_image)
        rgb = cv2.cvtColor(model_image, cv2.COLOR_BGR2RGB)
        input_data = (rgb.astype(np.float32) / 255.0)[None, ...]
        self.interpreter.set_tensor(self.input_index, input_data)
        self.interpreter.invoke()
        output = self.interpreter.get_tensor(self.output_index)[0]
        return self._parse(output, transform)

    def _parse(self, output: np.ndarray, transform: LetterboxTransform) -> List[Keypoint]:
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
            kp_x, kp_y = map_pose_point_to_source(
                float(output[base][best_index]),
                float(output[base + 1][best_index]),
                transform,
            )
            kp_score = float(output[base + 2][best_index])
            keypoints.append(
                Keypoint(
                    y=max(0.0, min(1.0, kp_y)),
                    x=max(0.0, min(1.0, kp_x)),
                    score=kp_score if kp_score > KP_THRESHOLD else 0.0,
                )
            )
        return keypoints


def letterbox_for_pose(image: np.ndarray) -> Tuple[np.ndarray, LetterboxTransform]:
    source_height, source_width = image.shape[:2]
    if source_width <= 0 or source_height <= 0:
        raise ValueError("Pose input image has invalid dimensions")
    scale = min(INPUT_SIZE / source_width, INPUT_SIZE / source_height)
    resized_width = max(1, int(round(source_width * scale)))
    resized_height = max(1, int(round(source_height * scale)))
    resized = cv2.resize(image, (resized_width, resized_height), interpolation=cv2.INTER_LINEAR)
    pad_x = (INPUT_SIZE - resized_width) // 2
    pad_y = (INPUT_SIZE - resized_height) // 2
    canvas = np.full((INPUT_SIZE, INPUT_SIZE, 3), 114, dtype=np.uint8)
    canvas[pad_y:pad_y + resized_height, pad_x:pad_x + resized_width] = resized
    return canvas, LetterboxTransform(
        source_width=source_width,
        source_height=source_height,
        scale=scale,
        pad_x=float(pad_x),
        pad_y=float(pad_y),
    )


def map_pose_point_to_source(
    raw_x: float,
    raw_y: float,
    transform: LetterboxTransform,
) -> Tuple[float, float]:
    # This model exports normalized coordinates, while some YOLO TFLite exports
    # use input pixels. Supporting both avoids silently collapsing nodes at (0, 0).
    model_x = raw_x * INPUT_SIZE if abs(raw_x) <= 2.0 else raw_x
    model_y = raw_y * INPUT_SIZE if abs(raw_y) <= 2.0 else raw_y
    source_x = (model_x - transform.pad_x) / max(transform.scale, 1e-6)
    source_y = (model_y - transform.pad_y) / max(transform.scale, 1e-6)
    return (
        max(0.0, min(1.0, source_x / transform.source_width)),
        max(0.0, min(1.0, source_y / transform.source_height)),
    )


def analyze_biomechanics(kps: List[Keypoint], img_w: int, img_h: int) -> Dict[str, float]:
    def px(i: int) -> Tuple[float, float]:
        return kps[i].x * img_w, kps[i].y * img_h

    lsx, lsy = px(5)
    rsx, rsy = px(6)
    lhx, lhy = px(11)
    rhx, rhy = px(12)
    lwx, _ = px(9)
    rwx, _ = px(10)
    lax, _ = px(15)
    rax, _ = px(16)

    shoulder_angle = math.degrees(math.atan2(rsy - lsy, rsx - lsx))
    hip_angle = math.degrees(math.atan2(rhy - lhy, rhx - lhx))
    x_factor = circular_angle_distance(shoulder_angle, hip_angle)

    hip_mid_x = (lhx + rhx) / 2.0
    hip_mid_y = (lhy + rhy) / 2.0
    sh_mid_x = (lsx + rsx) / 2.0
    sh_mid_y = (lsy + rsy) / 2.0
    spine_tilt = abs(math.degrees(math.atan2(sh_mid_x - hip_mid_x, -(sh_mid_y - hip_mid_y))))

    l_arm = abs(lsx - lwx)
    r_arm = abs(rsx - rwx)
    arm_symmetry = max(0.0, min(1.0, 1.0 - abs(l_arm - r_arm) / (max(l_arm, r_arm) + 1e-6)))
    visible_head_x = [kps[index].x * img_w for index in range(5) if kps[index].score > 0.1]
    head_mid_x = float(np.mean(visible_head_x)) if visible_head_x else sh_mid_x
    head_offset = min(2.0, abs(head_mid_x - sh_mid_x) / (abs(rsx - lsx) + 1e-6))

    left_dist = abs(lax - hip_mid_x)
    right_dist = abs(rax - hip_mid_x)
    weight_balance = max(
        0.0,
        min(1.0, 1.0 - abs(left_dist - right_dist) / (left_dist + right_dist + 1e-6)),
    )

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


def circular_angle_distance(first: float, second: float) -> float:
    return abs((first - second + 180.0) % 360.0 - 180.0)


def score_metric(value: float, low: float, high: float) -> float:
    if low <= value <= high:
        return 100.0
    distance = min(abs(value - low), abs(value - high))
    span = max(high - low, 1.0)
    return max(0.0, 100.0 - (distance / span) * 60.0)


def grade_for_score(score: float) -> str:
    if score >= 85:
        return "PRO"
    if score >= 70:
        return "ADVANCED"
    if score >= 55:
        return "INTER"
    return "BEGINNER"


def compute_score(bio: Dict[str, float]) -> Dict:
    """Fallback score used only when a real phase reference is unavailable."""
    standards = {
        # These are deliberately broad 2-D plausibility bands. A projected
        # camera view cannot support the old single-frame 45-60 degree rule.
        "xFactor": (0.0, 70.0, 0.15),
        "spineTilt": (5.0, 48.0, 0.20),
        "armSymmetry": (0.45, 1.0, 0.20),
        "headOffset": (0.0, 1.0, 0.20),
        "weightBalance": (0.35, 1.0, 0.25),
    }
    details: Dict[str, float] = {}
    total = 0.0
    for key, (low, high, weight) in standards.items():
        metric_score = score_metric(float(bio.get(key, 0.0)), low, high)
        details[key] = metric_score
        total += metric_score * weight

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

    return {"total": float(total), "grade": grade_for_score(total), "details": details, "tips": tips}


POSE_LANDMARK_WEIGHTS = {
    5: 1.3,
    6: 1.3,
    7: 1.0,
    8: 1.0,
    9: 1.35,
    10: 1.35,
    11: 1.3,
    12: 1.3,
    13: 0.85,
    14: 0.85,
    15: 0.7,
    16: 0.7,
}

POSE_ANGLE_TRIPLES = [
    (5, 7, 9),
    (6, 8, 10),
    (7, 5, 11),
    (8, 6, 12),
    (5, 11, 13),
    (6, 12, 14),
    (11, 13, 15),
    (12, 14, 16),
]


def calibrated_distance_score(
    distance: float,
    soft_tolerance: float,
    failure_distance: float,
    exponent: float = 1.0,
) -> float:
    """Map a distance to 0-100 while preserving separation in the useful range.

    Tiny deviations inside ``soft_tolerance`` are treated as detector noise.
    Beyond that band, a convex curve prevents the broad linear v3 mapping from
    compressing visibly different poses into a narrow score interval.
    """
    if not math.isfinite(distance):
        return 0.0
    if distance <= soft_tolerance:
        return 100.0
    span = max(failure_distance - soft_tolerance, 1e-6)
    remaining = max(0.0, 1.0 - (distance - soft_tolerance) / span)
    return float(100.0 * remaining ** max(0.1, exponent))


def robust_weighted_distance(distances: List[float], weights: List[float]) -> float:
    """Blend weighted mean and RMS so one bad joint matters without dominating."""
    if not distances or len(distances) != len(weights):
        return float("inf")
    values = np.asarray(distances, dtype=np.float64)
    weight_values = np.asarray(weights, dtype=np.float64)
    valid = np.isfinite(values) & np.isfinite(weight_values) & (weight_values > 0.0)
    if not np.any(valid):
        return float("inf")
    values = values[valid]
    weight_values = weight_values[valid]
    total_weight = float(np.sum(weight_values))
    mean = float(np.sum(values * weight_values) / max(total_weight, 1e-8))
    rms = float(math.sqrt(np.sum(values * values * weight_values) / max(total_weight, 1e-8)))
    return mean * 0.68 + rms * 0.32


def normalized_pose_points(keypoints: List[Keypoint], aspect_ratio: float) -> Dict[int, np.ndarray]:
    if len(keypoints) < NUM_KEYPOINTS:
        return {}

    def point(index: int) -> np.ndarray:
        return np.array([keypoints[index].x * aspect_ratio, keypoints[index].y], dtype=np.float64)

    required = (5, 6, 11, 12)
    if any(keypoints[index].score <= 0.1 for index in required):
        return {}
    shoulder_mid = (point(5) + point(6)) / 2.0
    hip_mid = (point(11) + point(12)) / 2.0
    torso = float(np.linalg.norm(shoulder_mid - hip_mid))
    shoulder_width = float(np.linalg.norm(point(5) - point(6)))
    hip_width = float(np.linalg.norm(point(11) - point(12)))
    scale = max(torso, shoulder_width, hip_width, 1e-4)
    return {
        index: (point(index) - hip_mid) / scale
        for index in POSE_LANDMARK_WEIGHTS
        if keypoints[index].score > 0.1
    }


def joint_angle(keypoints: List[Keypoint], triple: Tuple[int, int, int], aspect_ratio: float) -> Optional[float]:
    first, vertex, last = triple
    if any(index >= len(keypoints) or keypoints[index].score <= 0.1 for index in triple):
        return None
    center = np.array([keypoints[vertex].x * aspect_ratio, keypoints[vertex].y], dtype=np.float64)
    arm_a = np.array([keypoints[first].x * aspect_ratio, keypoints[first].y], dtype=np.float64) - center
    arm_b = np.array([keypoints[last].x * aspect_ratio, keypoints[last].y], dtype=np.float64) - center
    denominator = float(np.linalg.norm(arm_a) * np.linalg.norm(arm_b))
    if denominator <= 1e-8:
        return None
    cosine = float(np.clip(np.dot(arm_a, arm_b) / denominator, -1.0, 1.0))
    return float(math.degrees(math.acos(cosine)))


def score_pose_against_reference(
    keypoints: List[Keypoint],
    aspect_ratio: float,
    biomechanics: Dict[str, float],
    reference_keypoints: List[Keypoint],
    reference_aspect_ratio: float,
    reference_biomechanics: Dict[str, float],
) -> Dict:
    player_points = normalized_pose_points(keypoints, aspect_ratio)
    reference_points = normalized_pose_points(reference_keypoints, reference_aspect_ratio)
    common = sorted(set(player_points).intersection(reference_points))
    if len(common) < 6:
        return compute_score(biomechanics)

    def landmark_distance(mirrored: bool) -> float:
        distances = []
        weights = []
        for index in common:
            player = player_points[index].copy()
            if mirrored:
                player[0] *= -1.0
            confidence = min(keypoints[index].score, reference_keypoints[index].score)
            weight = POSE_LANDMARK_WEIGHTS[index] * max(0.04, confidence ** 1.5)
            distances.append(float(np.linalg.norm(player - reference_points[index])))
            weights.append(weight)
        return robust_weighted_distance(distances, weights)

    mean_landmark_distance = min(landmark_distance(False), landmark_distance(True))
    if not math.isfinite(mean_landmark_distance):
        mean_landmark_distance = 0.85
    landmark_score = calibrated_distance_score(
        mean_landmark_distance,
        soft_tolerance=0.025,
        failure_distance=0.85,
        exponent=1.45,
    )

    angle_differences = []
    angle_weights = []
    for triple in POSE_ANGLE_TRIPLES:
        player_angle = joint_angle(keypoints, triple, aspect_ratio)
        reference_angle = joint_angle(reference_keypoints, triple, reference_aspect_ratio)
        if player_angle is not None and reference_angle is not None:
            angle_differences.append(abs(player_angle - reference_angle))
            confidence = min(
                *(keypoints[index].score for index in triple),
                *(reference_keypoints[index].score for index in triple),
            )
            angle_weights.append(max(0.04, confidence ** 1.5))
    mean_angle_difference = robust_weighted_distance(angle_differences, angle_weights)
    if not math.isfinite(mean_angle_difference):
        mean_angle_difference = 65.0
    angle_score = calibrated_distance_score(
        mean_angle_difference,
        soft_tolerance=5.0,
        failure_distance=65.0,
        exponent=1.35,
    )

    tolerances = {
        "xFactor": 35.0,
        "spineTilt": 25.0,
        "armSymmetry": 0.50,
        "headOffset": 0.80,
        "weightBalance": 0.55,
    }
    bio_scores = []
    for key, tolerance in tolerances.items():
        difference = abs(float(biomechanics.get(key, 0.0)) - float(reference_biomechanics.get(key, 0.0)))
        bio_scores.append(max(0.0, 100.0 * (1.0 - difference / tolerance)))
    biomechanics_score = float(np.mean(bio_scores))
    quality_score = min(100.0, pose_quality(keypoints) * 125.0)

    reference_quality = min(1.0, pose_quality(reference_keypoints) / 0.80)
    player_quality = min(1.0, pose_quality(keypoints) / 0.80)
    landmark_coverage = min(1.0, len(common) / len(POSE_LANDMARK_WEIGHTS))
    angle_coverage = min(1.0, len(angle_differences) / len(POSE_ANGLE_TRIPLES))
    stage_reliability = 100.0 * (
        min(player_quality, reference_quality) * 0.45
        + landmark_coverage * 0.35
        + angle_coverage * 0.20
    )

    # Detection quality describes whether the measurement is trustworthy. It
    # must not award technique points, so v4 removes the old +5% quality bonus.
    total = (
        landmark_score * 0.55
        + angle_score * 0.30
        + biomechanics_score * 0.15
    )
    total = max(0.0, min(100.0, total))
    details = {
        "poseSimilarity": float(landmark_score),
        "jointAngles": float(angle_score),
        "biomechanics": float(biomechanics_score),
        "detectionQuality": float(quality_score),
        "stageReliability": float(max(0.0, min(100.0, stage_reliability))),
        "landmarkDistance": float(mean_landmark_distance),
        "meanAngleError": float(mean_angle_difference),
    }
    tips = []
    if landmark_score < 55.0:
        tips.append("整体姿态与该阶段参考差异较大，先对齐躯干、手腕和髋部位置。")
    if angle_score < 55.0:
        tips.append("关节角度差异明显，建议慢速练习手臂结构和膝髋配合。")
    if biomechanics_score < 55.0:
        tips.append("身体轴线和重心关系偏离参考，优先保持脊柱与髋部稳定。")
    if quality_score < 45.0:
        tips.append("本帧识别可信度偏低，建议保证全身入镜、光线充足并减少遮挡。")
    if not tips:
        tips.append("该阶段与参考动作较接近，继续保持当前姿态和节奏。")
    return {"total": float(total), "grade": grade_for_score(total), "details": details, "tips": tips}


def score_pose_transition(
    player_before: List[Keypoint],
    player_after: List[Keypoint],
    player_aspect_ratio: float,
    reference_before: List[Keypoint],
    reference_after: List[Keypoint],
    reference_aspect_ratio: float,
) -> Optional[Dict[str, float]]:
    """Compare how joint angles change between two adjacent swing phases."""
    errors = []
    weights = []
    mismatch_weight = 0.0
    direction_weight = 0.0
    for triple in POSE_ANGLE_TRIPLES:
        player_start = joint_angle(player_before, triple, player_aspect_ratio)
        player_end = joint_angle(player_after, triple, player_aspect_ratio)
        reference_start = joint_angle(reference_before, triple, reference_aspect_ratio)
        reference_end = joint_angle(reference_after, triple, reference_aspect_ratio)
        if None in (player_start, player_end, reference_start, reference_end):
            continue

        player_delta = float(player_end - player_start)
        reference_delta = float(reference_end - reference_start)
        confidence = min(
            *(player_before[index].score for index in triple),
            *(player_after[index].score for index in triple),
            *(reference_before[index].score for index in triple),
            *(reference_after[index].score for index in triple),
        )
        weight = max(0.04, confidence ** 1.5)
        errors.append(abs(player_delta - reference_delta))
        weights.append(weight)

        if abs(reference_delta) >= 8.0:
            direction_weight += weight
            if abs(player_delta) >= 4.0 and player_delta * reference_delta < 0.0:
                mismatch_weight += weight

    if len(errors) < 4:
        return None

    transition_error = robust_weighted_distance(errors, weights)
    transition_score = calibrated_distance_score(
        transition_error,
        soft_tolerance=5.0,
        failure_distance=70.0,
        exponent=1.30,
    )
    mismatch_ratio = mismatch_weight / max(direction_weight, 1e-8)
    transition_score *= max(0.70, 1.0 - mismatch_ratio * 0.22)

    all_poses = (player_before, player_after, reference_before, reference_after)
    pose_reliability = min(min(1.0, pose_quality(pose) / 0.80) for pose in all_poses)
    coverage = min(1.0, len(errors) / len(POSE_ANGLE_TRIPLES))
    reliability = 100.0 * (pose_reliability * 0.65 + coverage * 0.35)
    return {
        "score": float(max(0.0, min(100.0, transition_score))),
        "error": float(transition_error),
        "directionMismatch": float(mismatch_ratio),
        "reliability": float(max(0.0, min(100.0, reliability))),
    }


def apply_sequence_consistency(items: List[Dict]) -> None:
    """Blend adjacent-phase motion into each phase after the first one."""
    for index in range(1, len(items)):
        previous = items[index - 1]
        current = items[index]
        required = (
            "_keypoints",
            "_referenceKeypoints",
            "_aspectRatio",
            "_referenceAspectRatio",
        )
        if any(key not in previous or key not in current for key in required):
            continue
        transition = score_pose_transition(
            previous["_keypoints"],
            current["_keypoints"],
            float(current["_aspectRatio"]),
            previous["_referenceKeypoints"],
            current["_referenceKeypoints"],
            float(current["_referenceAspectRatio"]),
        )
        if transition is None:
            continue

        score = current.get("score", {})
        details = score.setdefault("details", {})
        static_total = float(score.get("total", 0.0))
        reliability = transition["reliability"] / 100.0
        blend = 0.12 + 0.08 * reliability
        total = static_total * (1.0 - blend) + transition["score"] * blend
        score["total"] = float(max(0.0, min(100.0, total)))
        score["grade"] = grade_for_score(score["total"])
        details["staticTotal"] = float(static_total)
        details["sequenceConsistency"] = float(transition["score"])
        details["sequenceReliability"] = float(transition["reliability"])
        details["transitionAngleError"] = float(transition["error"])
        if transition["score"] < 55.0:
            score.setdefault("tips", []).append(
                "相邻阶段的关节变化方向与参考不一致，建议按顺序慢挥并检查转换过程。"
            )
        if isinstance(current.get("comparison"), dict):
            current["comparison"]["score"] = score["total"]


PHASE_IMPORTANCE_WEIGHTS = {
    "P01": 0.65,
    "P02": 0.75,
    "P03": 0.90,
    "P04": 1.00,
    "P05": 1.05,
    "P06": 1.15,
    "P07": 1.20,
    "P08": 1.15,
    "P09": 1.20,
    "P10": 1.30,
    "P11": 1.00,
    "P12": 0.85,
}


def weighted_median(values: List[float], weights: List[float]) -> float:
    pairs = sorted(zip(values, weights), key=lambda pair: pair[0])
    threshold = sum(weight for _, weight in pairs) * 0.5
    cumulative = 0.0
    for value, weight in pairs:
        cumulative += weight
        if cumulative >= threshold:
            return float(value)
    return float(pairs[-1][0]) if pairs else 0.0


def aggregate_swing_score(items: List[Dict]) -> Dict[str, float]:
    """Reliability- and phase-aware robust aggregation for the swing total."""
    values = []
    base_weights = []
    reliabilities = []
    for item in items:
        score = item.get("score")
        if not isinstance(score, dict):
            continue
        value = float(score.get("total", float("nan")))
        if not math.isfinite(value):
            continue
        details = score.get("details", {})
        has_reference = all(key in details for key in SCORE_COMPONENT_KEYS)
        if has_reference:
            reliability = float(details.get("stageReliability", details.get("detectionQuality", 0.0)))
        else:
            reliability = min(45.0, float(details.get("detectionQuality", 35.0)))
        reliability = max(0.0, min(100.0, reliability))
        phase = str(item.get("phase", ""))
        importance = PHASE_IMPORTANCE_WEIGHTS.get(phase, 1.0)
        reliability_weight = 0.30 + 0.70 * (reliability / 100.0) ** 1.5
        values.append(value)
        base_weights.append(importance * reliability_weight)
        reliabilities.append(reliability)

    if not values:
        return {
            "totalScore": 0.0,
            "rawMean": 0.0,
            "weightedMean": 0.0,
            "robustCenter": 0.0,
            "effectivePhaseCount": 0.0,
            "averageReliability": 0.0,
        }

    center = weighted_median(values, base_weights)
    absolute_deviations = [abs(value - center) for value in values]
    mad = weighted_median(absolute_deviations, base_weights)
    huber_delta = max(12.0, min(24.0, 8.0 + mad * 2.5))
    robust_weights = []
    for value, weight in zip(values, base_weights):
        residual = abs(value - center)
        robust_weights.append(weight * min(1.0, huber_delta / max(residual, 1e-8)))

    weight_sum = sum(robust_weights)
    total_score = sum(value * weight for value, weight in zip(values, robust_weights)) / max(weight_sum, 1e-8)
    base_weight_sum = sum(base_weights)
    weighted_mean = sum(value * weight for value, weight in zip(values, base_weights)) / max(base_weight_sum, 1e-8)
    effective_count = weight_sum ** 2 / max(sum(weight * weight for weight in robust_weights), 1e-8)
    return {
        "totalScore": float(max(0.0, min(100.0, total_score))),
        "rawMean": float(np.mean(values)),
        "weightedMean": float(weighted_mean),
        "robustCenter": float(center),
        "huberDelta": float(huber_delta),
        "effectivePhaseCount": float(effective_count),
        "averageReliability": float(np.mean(reliabilities)),
    }


def compare_with_pro(
    bio: Dict[str, float],
    pro: str,
    reference_biomechanics: Optional[Dict[str, float]] = None,
    similarity_score: Optional[float] = None,
) -> Dict:
    standard = reference_biomechanics or PRO_STANDARDS.get(pro, PRO_STANDARDS["Rory McIlroy"])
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
    if similarity_score is None:
        similarity = 0.0
        for key, tolerance in tolerances.items():
            penalty = min(abs(deltas[key]) / tolerance, 1.0)
            metric_score = (1.0 - penalty) * 100.0
            similarity += metric_score * weights[key]
        similarity = max(5.0, min(100.0, similarity))
    else:
        similarity = max(0.0, min(100.0, float(similarity_score)))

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
    body_scores = [keypoints[i].score for i in range(5, min(len(keypoints), 17)) if keypoints[i].score > 0.1]
    if not body_scores:
        return 0.0
    coverage = len(body_scores) / 12.0
    return float(np.mean(body_scores) * (0.35 + 0.65 * min(1.0, coverage)))


def has_usable_pose(keypoints: List[Keypoint]) -> bool:
    if len(keypoints) < NUM_KEYPOINTS:
        return False
    visible = lambda index: keypoints[index].score > 0.1
    torso_ok = visible(5) and visible(6) and visible(11) and visible(12)
    hands_ok = visible(9) or visible(10)
    body_coverage = sum(1 for i in range(5, 17) if visible(i))
    return torso_ok and hands_ok and body_coverage >= 8 and pose_quality(keypoints) >= 0.28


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
                valid=has_usable_pose(keypoints),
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


def detect_motion_window(samples: List[TimelineSample]) -> Tuple[float, float]:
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


def detect_swing_anchors(samples: List[TimelineSample], duration_ms: float) -> Optional[SwingAnchors]:
    hands = [sample for sample in samples if sample.valid and sample.hand_y is not None]
    if len(hands) < 12:
        return None

    best = None
    for index, candidate in enumerate(hands):
        pre = [
            sample for sample in hands[:index]
            if 500.0 <= candidate.time_ms - sample.time_ms <= 5000.0
        ]
        post = [
            sample for sample in hands[index + 1:]
            if 280.0 <= sample.time_ms - candidate.time_ms <= 3000.0
        ]
        if not pre or not post:
            continue
        address_peak = max(pre, key=lambda sample: sample.hand_y or 0.0)
        impact_peak = max(post, key=lambda sample: sample.hand_y or 0.0)
        rise = (address_peak.hand_y or 0.0) - (candidate.hand_y or 0.0)
        fall = (impact_peak.hand_y or 0.0) - (candidate.hand_y or 0.0)
        if rise < 0.08 or fall < 0.08:
            continue
        cycle_score = min(rise, fall) + 0.45 * (rise + fall)
        if best is None or cycle_score > best[0]:
            best = (cycle_score, index, address_peak, impact_peak, rise, fall)

    if best is None:
        return None

    cycle_score, top_index, address_peak, _, rise, fall = best
    top_sample = hands[top_index]
    top_threshold = (top_sample.hand_y or 0.0) + max(0.018, min(rise, fall) * 0.10)
    left = top_index
    right = top_index
    while left > 0:
        previous = hands[left - 1]
        current = hands[left]
        if current.time_ms - previous.time_ms > 160.0 or (previous.hand_y or 1.0) > top_threshold:
            break
        left -= 1
    while right + 1 < len(hands):
        current = hands[right]
        following = hands[right + 1]
        if following.time_ms - current.time_ms > 160.0 or (following.hand_y or 1.0) > top_threshold:
            break
        right += 1

    top_region = hands[left:right + 1]
    top_ms = float(np.median([sample.time_ms for sample in top_region]))
    transition_ms = top_region[-1].time_ms

    impact_candidates = [
        sample for sample in hands
        if transition_ms + 80.0 <= sample.time_ms <= min(duration_ms, transition_ms + 2400.0)
    ]
    if not impact_candidates:
        return None
    impact = max(impact_candidates, key=lambda sample: sample.hand_y or 0.0)
    top_y = min(sample.hand_y or 1.0 for sample in top_region)
    impact_y = impact.hand_y or top_y
    if impact_y - top_y < 0.08:
        return None

    address_candidates = [
        sample for sample in hands
        if max(0.0, top_ms - 5000.0) <= sample.time_ms <= top_region[0].time_ms - 400.0
    ]
    if address_candidates:
        high_hand_threshold = top_y + rise * 0.88
        stable_address = [sample for sample in address_candidates if (sample.hand_y or 0.0) >= high_hand_threshold]
        address = min(
            stable_address or address_candidates,
            key=lambda sample: sample.motion_score - sample.pose_quality * 0.08,
        )
    else:
        address = address_peak

    finish_threshold = impact_y - (impact_y - top_y) * 0.52
    finish = None
    finish_candidates = [
        sample for sample in hands
        if impact.time_ms + 520.0 <= sample.time_ms <= min(duration_ms, impact.time_ms + 3200.0)
    ]
    for candidate in finish_candidates:
        future = [
            sample for sample in finish_candidates
            if candidate.time_ms <= sample.time_ms <= candidate.time_ms + 520.0
        ]
        if len(future) < 3:
            continue
        hand_values = [sample.hand_y or 0.0 for sample in future]
        if (candidate.hand_y or 1.0) <= finish_threshold and max(hand_values) - min(hand_values) <= 0.045:
            finish = candidate
            break
    if finish is None:
        fallback_time = min(duration_ms, impact.time_ms + 1400.0)
        finish = min(hands, key=lambda sample: abs(sample.time_ms - fallback_time))

    finish_ms = max(impact.time_ms + 400.0, finish.time_ms)
    confidence = max(0.0, min(1.0, cycle_score / 0.55))
    return SwingAnchors(
        address_ms=max(0.0, min(address.time_ms, top_ms - 400.0)),
        top_ms=top_ms,
        transition_ms=max(top_ms + 40.0, transition_ms),
        impact_ms=max(transition_ms + 120.0, impact.time_ms),
        finish_ms=min(duration_ms, finish_ms),
        confidence=confidence,
    )


def detect_window(samples: List[TimelineSample], duration_ms: Optional[float] = None) -> Tuple[float, float]:
    if not samples:
        return 0.0, 0.0
    duration = duration_ms if duration_ms is not None else samples[-1].time_ms
    anchors = detect_swing_anchors(samples, duration)
    if anchors is not None:
        return anchors.address_ms, anchors.finish_ms
    return detect_motion_window(samples)


def build_tempo_analysis(anchors: Optional[SwingAnchors]) -> Optional[Dict]:
    """Build golf-specific timing metrics from the detected swing anchors.

    The conventional tempo ratio compares address-to-top (backswing) with
    top-to-impact (downswing). Transition dwell is also exposed separately so
    the client can distinguish a rushed change of direction from a slow
    backswing.
    """
    if anchors is None:
        return None

    backswing_ms = max(0.0, anchors.top_ms - anchors.address_ms)
    downswing_ms = max(0.0, anchors.impact_ms - anchors.top_ms)
    transition_ms = max(0.0, anchors.transition_ms - anchors.top_ms)
    follow_through_ms = max(0.0, anchors.finish_ms - anchors.impact_ms)
    total_ms = max(0.0, anchors.finish_ms - anchors.address_ms)
    if backswing_ms < 200.0 or downswing_ms < 120.0:
        return None

    ratio = backswing_ms / downswing_ms
    ratio_score = max(0.0, 100.0 - abs(ratio - 3.0) * 32.0)
    transition_share = transition_ms / downswing_ms
    transition_score = max(0.0, 100.0 - max(0.0, transition_share - 0.58) * 120.0)
    score = max(0.0, min(100.0, ratio_score * 0.82 + transition_score * 0.18))

    if score >= 85.0:
        rating = "节奏稳定"
    elif score >= 70.0:
        rating = "接近目标"
    else:
        rating = "建议调整"

    advice = []
    if ratio < 2.5:
        advice.append("上杆相对偏快，练习用更平稳的节拍到达顶点。")
    elif ratio > 3.5:
        advice.append("上杆相对偏慢，减少顶点前的等待并保持连续转动。")
    else:
        advice.append("上杆与下杆比例接近 3:1，继续保持当前节拍。")

    if transition_ms < 80.0:
        advice.append("转换较急，顶点处先由下肢启动，再让手臂自然落下。")
    elif transition_share > 0.58:
        advice.append("顶点停顿占比较高，尝试让上杆和下杆衔接得更连续。")
    else:
        advice.append("顶点转换衔接自然，可用相同节拍重复练习。")

    return {
        "backswingMs": float(backswing_ms),
        "downswingMs": float(downswing_ms),
        "transitionMs": float(transition_ms),
        "followThroughMs": float(follow_through_ms),
        "totalSwingMs": float(total_ms),
        "ratio": float(ratio),
        "score": float(round(score, 1)),
        "rating": rating,
        "advice": advice,
    }


def build_phase_times(samples: List[TimelineSample], duration_ms: float) -> List[float]:
    anchors = detect_swing_anchors(samples, duration_ms)
    if anchors is None:
        window_start, window_end = detect_motion_window(samples)
        return [
            window_start + (window_end - window_start) * i / max(len(PHASES) - 1, 1)
            for i in range(len(PHASES))
        ]

    def lerp(a: float, b: float, ratio: float) -> float:
        return max(0.0, min(duration_ms, a + (b - a) * ratio))

    return [
        anchors.address_ms,
        lerp(anchors.address_ms, anchors.top_ms, 0.24),
        lerp(anchors.address_ms, anchors.top_ms, 0.52),
        lerp(anchors.address_ms, anchors.top_ms, 0.80),
        anchors.top_ms,
        anchors.transition_ms,
        lerp(anchors.transition_ms, anchors.impact_ms, 0.52),
        anchors.impact_ms,
        lerp(anchors.impact_ms, anchors.finish_ms, 0.42),
        anchors.finish_ms,
    ]


def build_position_times(samples: List[TimelineSample], duration_ms: float, count: int) -> List[float]:
    if count <= 0:
        return []
    if count == len(PHASES):
        return build_phase_times(samples, duration_ms)
    swing = detect_swing_anchors(samples, duration_ms)
    if swing is None:
        window_start, window_end = detect_motion_window(samples)
        return [window_start + (window_end - window_start) * i / max(count - 1, 1) for i in range(count)]
    if count == 12:
        def lerp(a: float, b: float, ratio: float) -> float:
            return a + (b - a) * ratio
        return [
            swing.address_ms,
            lerp(swing.address_ms, swing.top_ms, 0.18),
            lerp(swing.address_ms, swing.top_ms, 0.38),
            lerp(swing.address_ms, swing.top_ms, 0.60),
            lerp(swing.address_ms, swing.top_ms, 0.82),
            swing.top_ms,
            swing.transition_ms,
            lerp(swing.transition_ms, swing.impact_ms, 0.36),
            lerp(swing.transition_ms, swing.impact_ms, 0.72),
            swing.impact_ms,
            lerp(swing.impact_ms, swing.finish_ms, 0.42),
            swing.finish_ms,
        ]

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


def stabilize_position_times(times: List[float], duration_ms: float) -> List[float]:
    """Keep phase targets ordered and separated before local frame search."""
    if not times:
        return []
    duration = max(0.0, float(duration_ms))
    result = [max(0.0, min(duration, float(value))) for value in times]
    if len(result) == 1:
        return result

    source_span = max(0.0, max(result) - min(result))
    adaptive_gap = min(80.0, max(20.0, source_span / max(len(result) - 1, 1) * 0.18))
    for index in range(1, len(result)):
        result[index] = max(result[index], result[index - 1] + adaptive_gap)

    if result[-1] > duration:
        result[-1] = duration
        for index in range(len(result) - 2, -1, -1):
            result[index] = min(result[index], result[index + 1] - adaptive_gap)
    if result[0] < 0.0:
        result[0] = 0.0
        for index in range(1, len(result)):
            result[index] = max(result[index], result[index - 1] + adaptive_gap)
    return [float(max(0.0, min(duration, value))) for value in result]


def position_time_bounds(times: List[float], index: int, duration_ms: float) -> Tuple[float, float]:
    if not times:
        return 0.0, max(0.0, duration_ms)
    lower = 0.0 if index == 0 else (times[index - 1] + times[index]) / 2.0
    upper = duration_ms if index == len(times) - 1 else (times[index] + times[index + 1]) / 2.0
    return float(max(0.0, lower)), float(min(duration_ms, upper))


def refine_position_time(samples: List[TimelineSample], phase: str, estimate_ms: float, duration_ms: float) -> float:
    if not samples:
        return estimate_ms

    window = 100.0
    candidates = [
        sample for sample in samples
        if sample.valid and abs(sample.time_ms - estimate_ms) <= window
    ]
    if not candidates:
        return estimate_ms

    return min(
        candidates,
        key=lambda sample: abs(sample.time_ms - estimate_ms) - sample.pose_quality * 12.0,
    ).time_ms


def pick_frame(
    capture: cv2.VideoCapture,
    detector: PoseDetector,
    target_ms: float,
    duration_ms: float,
    min_time_ms: float = 0.0,
    max_time_ms: Optional[float] = None,
) -> Optional[PickedFrame]:
    best: Optional[PickedFrame] = None
    best_score = -1.0
    lower = max(0.0, min(duration_ms, min_time_ms))
    upper = max(lower, min(duration_ms, duration_ms if max_time_ms is None else max_time_ms))
    candidate_times = {
        float(max(lower, min(upper, target_ms + delta)))
        for delta in np.arange(-90.0, 91.0, 15.0)
    }
    candidate_times.add(float(max(lower, min(upper, target_ms))))
    for t in sorted(candidate_times):
        capture.set(cv2.CAP_PROP_POS_MSEC, t)
        ok, frame = capture.read()
        if not ok:
            continue
        keypoints = detector.detect(frame)
        quality = pose_quality(keypoints)
        final_score = quality - 0.15 * abs(t - target_ms) / 120.0
        if has_usable_pose(keypoints) and final_score > best_score:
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


def pro_reference_dir(pro: str) -> str:
    return os.path.join(ROOT_DIR, "backend", "assets", "pro_refs", pro_slug(pro))


def reference_metadata_path(pro: str) -> str:
    return os.path.join(pro_reference_dir(pro), REFERENCE_METADATA_FILE)


def pro_source_media_dir(pro: str) -> str:
    return os.path.join(pro_reference_dir(pro), PRO_SOURCE_MEDIA_DIR)


def safe_filename(name: str, default_name: str) -> str:
    base = os.path.basename(name or default_name).strip()
    if not base:
        base = default_name
    stem, ext = os.path.splitext(base)
    stem = re.sub(r"[^A-Za-z0-9._-]+", "_", stem).strip("._-") or "upload"
    ext = re.sub(r"[^A-Za-z0-9.]+", "", ext)[:12] or os.path.splitext(default_name)[1]
    return f"{time.time_ns()}_{stem}{ext.lower()}"


async def save_upload_file(upload: UploadFile, target_dir: str, default_name: str) -> str:
    os.makedirs(target_dir, exist_ok=True)
    target_path = os.path.join(target_dir, safe_filename(upload.filename or default_name, default_name))
    with open(target_path, "wb") as output:
        while True:
            chunk = await upload.read(UPLOAD_CHUNK_SIZE)
            if not chunk:
                break
            output.write(chunk)
    return target_path


def load_reference_metadata(pro: str) -> Dict:
    path = reference_metadata_path(pro)
    if not os.path.exists(path):
        return {}
    try:
        with open(path, "r", encoding="utf-8") as file:
            metadata = json.load(file)
        return metadata if isinstance(metadata, dict) else {}
    except (OSError, json.JSONDecodeError):
        return {}


def get_pro_sequence_ref(pro: str) -> Dict:
    ref = dict(PRO_SEQUENCE_REFS.get(pro, {}))
    metadata = load_reference_metadata(pro)
    if metadata:
        ref.update(metadata)
    # Imported sequences are physical slots. Always project those slots across
    # the complete P01-P12 swing instead of trusting stale P01-P08 metadata.
    frame_count = int(ref.get("frames", len(DEFAULT_POSITIONS)))
    if ref.get("sourceMode"):
        ref["positionNames"] = evenly_spaced_positions(frame_count)
    return ref


def phase_index_for_sequence(phase: str, frames: int) -> int:
    if phase.startswith("P") and phase[1:].isdigit():
        position_index = max(0, min(len(DEFAULT_POSITIONS) - 1, int(phase[1:]) - 1))
        return int(round(position_index * (frames - 1) / max(len(DEFAULT_POSITIONS) - 1, 1)))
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


def write_jpeg_file(path: str, image: np.ndarray, quality: int = 92) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    ok, buffer = cv2.imencode(".jpg", image, [int(cv2.IMWRITE_JPEG_QUALITY), quality])
    if not ok:
        raise RuntimeError(f"Could not write image: {path}")
    buffer.tofile(path)


def build_sequence_collage(frames: List[np.ndarray], thumb_width: int = 240, thumb_height: int = 180) -> np.ndarray:
    thumbs = []
    for frame in frames:
        if frame.size == 0:
            continue
        h, w = frame.shape[:2]
        scale = min(thumb_width / max(w, 1), thumb_height / max(h, 1))
        resized = cv2.resize(
            frame,
            (max(1, int(w * scale)), max(1, int(h * scale))),
            interpolation=cv2.INTER_AREA,
        )
        canvas = np.full((thumb_height, thumb_width, 3), 255, dtype=np.uint8)
        y0 = (thumb_height - resized.shape[0]) // 2
        x0 = (thumb_width - resized.shape[1]) // 2
        canvas[y0:y0 + resized.shape[0], x0:x0 + resized.shape[1]] = resized
        thumbs.append(canvas)
    if not thumbs:
        return np.full((thumb_height, thumb_width, 3), 255, dtype=np.uint8)
    return np.hstack(thumbs)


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


def load_real_pro_reference_frame(pro: str, phase: str) -> Optional[np.ndarray]:
    base_dir = pro_reference_dir(pro)
    ref = get_pro_sequence_ref(pro)
    frame_count = max(1, int(ref.get("frames", len(DEFAULT_POSITIONS))))
    positions = ref.get("positionNames") or evenly_spaced_positions(frame_count)
    slot_index = next(
        (index for index, position in enumerate(positions) if position.get("phase") == phase),
        phase_index_for_sequence(phase, frame_count),
    )
    slot_name = f"P{slot_index + 1:02d}"
    for ext in ("jpg", "jpeg", "png"):
        phase_image = read_image_file(os.path.join(base_dir, f"{slot_name}.{ext}"))
        if phase_image is not None:
            return limit_image_size(phase_image, max_width=700, max_height=700)

    sequence = None
    part_sequence = load_part_sequence(base_dir, ref)
    if part_sequence:
        frame_index = phase_index_for_sequence(phase, len(part_sequence))
        return limit_image_size(part_sequence[frame_index], max_width=700, max_height=700)

    for ext in ("jpg", "jpeg", "png"):
        sequence = read_image_file(os.path.join(base_dir, f"sequence.{ext}"))
        if sequence is not None:
            break
    if sequence is None:
        return None
    return crop_sequence_frame(
        sequence=sequence,
        phase=phase,
        frames=int(ref.get("frames", 10)),
        rows=int(ref.get("rows", 1)),
        cols=int(ref.get("cols")) if ref.get("cols") else None,
        order=ref.get("order"),
        phase_slots=ref.get("phaseSlots"),
    )


def load_real_pro_reference_image(pro: str, phase: str) -> Optional[str]:
    frame = load_real_pro_reference_frame(pro, phase)
    return encode_jpeg(frame, quality=90) if frame is not None else None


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
    ref = get_pro_sequence_ref(pro)
    real_image = load_real_pro_reference_image(pro, phase)
    return {
        "player": pro,
        "image": real_image or generate_pro_reference_image(pro, phase, display_name),
        "note": PRO_PHASE_NOTES.get(pro, {}).get(phase, ""),
        "sourceUrl": ref.get("sourceUrl") or PRO_SOURCES.get(pro, ""),
        "mode": ref.get("sourceMode") if real_image and ref.get("sourceMode") else ("real" if real_image else "fallback"),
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


SCORE_COMPONENT_KEYS = (
    "poseSimilarity",
    "jointAngles",
    "biomechanics",
    "detectionQuality",
)


def build_score_summary(items: List[Dict], swing_anchors: Optional[SwingAnchors]) -> Dict:
    """Explain score quality separately from the player's swing score."""
    scored_items = [item for item in items if isinstance(item.get("score"), dict)]
    if not scored_items:
        return {
            "confidence": 0.0,
            "confidenceLevel": "较低",
            "phaseSpread": 0.0,
            "consistencyScore": 0.0,
            "referenceCoverage": 0.0,
            "analyzedPhaseCount": 0,
            "strongestPhase": None,
            "weakestPhase": None,
            "components": {},
            "message": "没有足够的阶段数据评估评分可信度。",
        }

    phase_scores = [float(item["score"].get("total", 0.0)) for item in scored_items]
    strongest = max(scored_items, key=lambda item: float(item["score"].get("total", 0.0)))
    weakest = min(scored_items, key=lambda item: float(item["score"].get("total", 0.0)))

    def phase_summary(item: Dict) -> Dict:
        return {
            "phase": str(item.get("phase", "")),
            "displayName": str(item.get("displayName", item.get("phase", ""))),
            "chineseName": str(item.get("chineseName", item.get("displayName", "阶段"))),
            "positionIndex": int(item.get("positionIndex", 0)),
            "score": float(item["score"].get("total", 0.0)),
        }

    reference_items = [
        item for item in scored_items
        if all(key in item["score"].get("details", {}) for key in SCORE_COMPONENT_KEYS)
    ]
    reference_coverage = len(reference_items) / len(scored_items)
    component_averages = {}
    for key in SCORE_COMPONENT_KEYS:
        values = [
            float(item["score"]["details"][key])
            for item in reference_items
            if key in item["score"].get("details", {})
        ]
        if values:
            component_averages[key] = float(np.mean(values))

    sequence_values = [
        float(item["score"]["details"]["sequenceConsistency"])
        for item in scored_items
        if "sequenceConsistency" in item["score"].get("details", {})
    ]
    if sequence_values:
        component_averages["sequenceConsistency"] = float(np.mean(sequence_values))

    detection_quality = component_averages.get("detectionQuality", 0.0)
    stage_reliabilities = [
        float(item["score"]["details"].get("stageReliability", detection_quality))
        for item in reference_items
    ]
    measurement_quality = (
        float(np.mean(stage_reliabilities))
        if stage_reliabilities
        else detection_quality
    )
    anchor_quality = max(0.0, min(100.0, (swing_anchors.confidence if swing_anchors else 0.0) * 100.0))
    phase_coverage = min(100.0, len(scored_items) / len(DEFAULT_POSITIONS) * 100.0)
    confidence = (
        anchor_quality * 0.35
        + measurement_quality * 0.35
        + reference_coverage * 100.0 * 0.20
        + phase_coverage * 0.10
    )
    confidence = max(0.0, min(100.0, confidence))
    confidence_level = (
        "高" if confidence >= 85.0
        else "良好" if confidence >= 70.0
        else "一般" if confidence >= 50.0
        else "较低"
    )
    phase_spread = max(phase_scores) - min(phase_scores)
    consistency_score = max(0.0, 100.0 - float(np.std(phase_scores)) * 2.5)

    return {
        "confidence": float(confidence),
        "confidenceLevel": confidence_level,
        "phaseSpread": float(phase_spread),
        "consistencyScore": float(consistency_score),
        "referenceCoverage": float(reference_coverage),
        "analyzedPhaseCount": len(scored_items),
        "strongestPhase": phase_summary(strongest),
        "weakestPhase": phase_summary(weakest),
        "components": component_averages,
        "message": (
            f"本次分析覆盖 {len(scored_items)} 个阶段，职业参考匹配率 "
            f"{reference_coverage * 100.0:.0f}%。可信度反映识别质量，不代表技术水平。"
        ),
    }


def empty_biomechanics() -> Dict[str, float]:
    return {
        "xFactor": 0.0,
        "shoulderAngle": 0.0,
        "hipAngle": 0.0,
        "spineTilt": 0.0,
        "armSymmetry": 0.0,
        "headOffset": 0.0,
        "weightBalance": 0.0,
        "xfStretch": 0.0,
    }


def save_reference_metadata(pro: str, source_mode: str, source_name: str) -> None:
    metadata = {
        "frames": REFERENCE_IMPORT_FRAME_COUNT,
        "rows": 1,
        "cols": REFERENCE_IMPORT_FRAME_COUNT,
        "order": list(range(REFERENCE_IMPORT_FRAME_COUNT)),
        "positionNames": REFERENCE_IMPORT_POSITIONS,
        "sourceMode": source_mode,
        "sourceUrl": f"local:{source_mode}:{source_name}",
    }
    os.makedirs(pro_reference_dir(pro), exist_ok=True)
    with open(reference_metadata_path(pro), "w", encoding="utf-8") as file:
        json.dump(metadata, file, ensure_ascii=False, indent=2)


def build_reference_result(pro: str, frames: List[np.ndarray], source_mode: str) -> Dict:
    detector = PoseDetector(MODEL_PATH)
    items = []
    for position, frame in zip(REFERENCE_IMPORT_POSITIONS, frames):
        phase_name = position["phase"]
        display_name = position["displayName"]
        chinese_name = position["chineseName"]
        keypoints = detector.detect(frame)
        if keypoints:
            biomechanics = analyze_biomechanics(keypoints, frame.shape[1], frame.shape[0])
            score = score_pose_against_reference(
                keypoints,
                frame.shape[1] / max(frame.shape[0], 1),
                biomechanics,
                keypoints,
                frame.shape[1] / max(frame.shape[0], 1),
                biomechanics,
            )
            rendered = draw_keypoints(frame, keypoints)
            comparison = compare_with_pro(
                biomechanics,
                pro,
                reference_biomechanics=biomechanics,
                similarity_score=score["total"],
            )
        else:
            biomechanics = empty_biomechanics()
            score = compute_score(biomechanics)
            rendered = limit_image_size(frame)
            comparison = None
        item = {
            "phase": phase_name,
            "positionIndex": len(items) + 1,
            "displayName": display_name,
            "chineseName": chinese_name,
            "timestampMs": 0.0,
            "image": encode_jpeg(rendered),
            "biomechanics": biomechanics,
            "score": score,
            "comparison": comparison,
            "proReference": {
                "player": pro,
                "image": encode_jpeg(limit_image_size(frame, max_width=700, max_height=700), quality=90),
                "note": PRO_PHASE_NOTES.get(pro, {}).get(phase_name, ""),
                "sourceUrl": f"local:{source_mode}",
                "mode": source_mode,
            },
            "_image": rendered,
        }
        items.append(item)

    if not items:
        raise HTTPException(status_code=422, detail="Could not build reference frames")

    public_items = []
    for item in items:
        public_item = dict(item)
        public_item.pop("_image", None)
        public_items.append(public_item)

    total_score = float(sum(item["score"]["total"] for item in items) / len(items))
    return {
        "totalScore": total_score,
        "grade": grade_for_score(total_score),
        "pro": pro,
        "sourceMode": source_mode,
        "summaryImage": build_summary_image(items),
        "poses": public_items,
    }


def import_reference_images(pro: str, image_path: str, source_name: str) -> Dict:
    sequence = read_image_file(image_path)
    if sequence is None:
        raise HTTPException(status_code=400, detail="Could not read uploaded reference image")

    target_dir = pro_reference_dir(pro)
    os.makedirs(target_dir, exist_ok=True)
    write_jpeg_file(os.path.join(target_dir, "sequence.jpg"), sequence, quality=92)

    frames = []
    for slot_index, position in enumerate(REFERENCE_IMPORT_POSITIONS):
        crop = crop_sequence_frame(
            sequence=sequence,
            phase=position["phase"],
            frames=REFERENCE_IMPORT_FRAME_COUNT,
            rows=1,
            cols=REFERENCE_IMPORT_FRAME_COUNT,
            order=list(range(REFERENCE_IMPORT_FRAME_COUNT)),
        )
        frames.append(crop)
        write_jpeg_file(os.path.join(target_dir, f"P{slot_index + 1:02d}.jpg"), crop, quality=92)

    save_reference_metadata(pro, "image", source_name)
    return build_reference_result(pro, frames, "image")


def import_reference_video(video_path: str, pro: str, source_name: str) -> Dict:
    detector = PoseDetector(MODEL_PATH)
    capture = cv2.VideoCapture(video_path)
    if not capture.isOpened():
        raise HTTPException(status_code=400, detail="Could not open uploaded reference video")
    fps = capture.get(cv2.CAP_PROP_FPS) or 30.0
    frame_count = capture.get(cv2.CAP_PROP_FRAME_COUNT) or 0.0
    duration_ms = (frame_count / fps) * 1000.0
    if duration_ms <= 0:
        capture.release()
        raise HTTPException(status_code=400, detail="Uploaded reference video has no readable duration")

    timeline = smooth_timeline(scan_timeline(capture, detector, duration_ms, step_ms=40.0))
    if not timeline:
        capture.release()
        raise HTTPException(status_code=422, detail="No readable pose frames found in reference video")

    target_dir = pro_reference_dir(pro)
    os.makedirs(target_dir, exist_ok=True)
    phase_times = build_position_times(timeline, duration_ms, REFERENCE_IMPORT_FRAME_COUNT)
    frames = []
    usable_frames = 0
    for slot_index, (position, target_ms) in enumerate(zip(REFERENCE_IMPORT_POSITIONS, phase_times)):
        phase_name = position["phase"]
        target_ms = refine_position_time(timeline, phase_name, target_ms, duration_ms)
        picked = pick_frame(capture, detector, target_ms, duration_ms)
        if picked is not None:
            frame = picked.image
            usable_frames += 1
        else:
            capture.set(cv2.CAP_PROP_POS_MSEC, target_ms)
            ok, frame = capture.read()
            if ok:
                usable_frames += 1
            else:
                frame = np.full((480, 640, 3), 255, dtype=np.uint8)
        frame = limit_image_size(frame, max_width=900, max_height=900)
        frames.append(frame)
        write_jpeg_file(os.path.join(target_dir, f"P{slot_index + 1:02d}.jpg"), frame, quality=92)
    capture.release()

    if usable_frames == 0:
        raise HTTPException(status_code=422, detail="Could not extract usable reference frames")

    write_jpeg_file(os.path.join(target_dir, "sequence.jpg"), build_sequence_collage(frames), quality=92)
    save_reference_metadata(pro, "video", source_name)
    return build_reference_result(pro, frames, "video")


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
    ref = get_pro_sequence_ref(pro)
    position_count = int(ref.get("frames", len(PHASES)))
    if position_count == len(PHASES) and not ref.get("positionNames"):
        positions = [
            {"phase": phase, "displayName": display, "chineseName": chinese}
            for phase, display, chinese in PHASES
        ]
    else:
        positions = (ref.get("positionNames") or evenly_spaced_positions(position_count))[:position_count]
    phase_times = build_position_times(timeline, duration_ms, position_count)
    swing_anchors = detect_swing_anchors(timeline, duration_ms)
    tempo_analysis = build_tempo_analysis(swing_anchors)

    refined_times = [
        refine_position_time(timeline, position["phase"], target_ms, duration_ms)
        for position, target_ms in zip(positions, phase_times)
    ]
    phase_times = stabilize_position_times(refined_times, duration_ms)

    items = []
    for slot_index, (position, target_ms) in enumerate(zip(positions, phase_times)):
        phase_name = position["phase"]
        display_name = position["displayName"]
        chinese_name = position["chineseName"]
        lower_bound, upper_bound = position_time_bounds(phase_times, slot_index, duration_ms)
        picked = pick_frame(
            capture,
            detector,
            target_ms,
            duration_ms,
            min_time_ms=lower_bound,
            max_time_ms=upper_bound,
        )
        if picked is None:
            continue
        rendered = draw_keypoints(picked.image, picked.keypoints)
        reference_frame = load_real_pro_reference_frame(pro, phase_name)
        reference_keypoints = detector.detect(reference_frame) if reference_frame is not None else []
        has_phase_reference = reference_frame is not None and has_usable_pose(reference_keypoints)
        if has_phase_reference:
            reference_biomechanics = analyze_biomechanics(
                reference_keypoints,
                reference_frame.shape[1],
                reference_frame.shape[0],
            )
            picked.score = score_pose_against_reference(
                picked.keypoints,
                picked.image.shape[1] / max(picked.image.shape[0], 1),
                picked.biomechanics,
                reference_keypoints,
                reference_frame.shape[1] / max(reference_frame.shape[0], 1),
                reference_biomechanics,
            )
            comparison = compare_with_pro(
                picked.biomechanics,
                pro,
                reference_biomechanics=reference_biomechanics,
                similarity_score=picked.score["total"],
            )
        else:
            picked.score = compute_score(picked.biomechanics)
            comparison = compare_with_pro(picked.biomechanics, pro)
        pro_reference = build_pro_reference(pro, phase_name, display_name)
        phase_position_index = (
            int(phase_name[1:])
            if phase_name.startswith("P") and phase_name[1:].isdigit()
            else slot_index + 1
        )
        item = {
            "phase": phase_name,
            "positionIndex": phase_position_index,
            "displayName": display_name,
            "chineseName": chinese_name,
            "timestampMs": picked.time_ms,
            "targetTimestampMs": float(target_ms),
            "image": encode_jpeg(rendered),
            "biomechanics": picked.biomechanics,
            "score": picked.score,
            "comparison": comparison,
            "proReference": pro_reference,
            "_image": rendered,
        }
        if has_phase_reference:
            item.update({
                "_keypoints": picked.keypoints,
                "_referenceKeypoints": reference_keypoints,
                "_aspectRatio": picked.image.shape[1] / max(picked.image.shape[0], 1),
                "_referenceAspectRatio": reference_frame.shape[1] / max(reference_frame.shape[0], 1),
            })
        items.append(item)
    capture.release()

    if not items:
        raise HTTPException(status_code=422, detail="Could not detect usable swing positions")

    apply_sequence_consistency(items)
    aggregation = aggregate_swing_score(items)
    total_score = aggregation["totalScore"]
    public_items = []
    for item in items:
        public_item = {
            key: value
            for key, value in item.items()
            if not key.startswith("_")
        }
        public_items.append(public_item)
    return {
        "totalScore": total_score,
        "grade": grade_for_score(total_score),
        "pro": pro,
        "summaryImage": build_summary_image(items),
        "poses": public_items,
        "tempo": tempo_analysis,
        "scoreSummary": build_score_summary(items, swing_anchors),
        "analysisDiagnostics": {
            "algorithmVersion": "phase-reference-v4+sequence-consistency-v1+wrist-trajectory-v2",
            "durationMs": float(duration_ms),
            "swingWindowMs": [
                float(swing_anchors.address_ms),
                float(swing_anchors.finish_ms),
            ] if swing_anchors else None,
            "anchorTimesMs": {
                "address": float(swing_anchors.address_ms),
                "top": float(swing_anchors.top_ms),
                "transition": float(swing_anchors.transition_ms),
                "impact": float(swing_anchors.impact_ms),
                "finish": float(swing_anchors.finish_ms),
            } if swing_anchors else None,
            "confidence": float(swing_anchors.confidence) if swing_anchors else 0.0,
            "selectedTimesMs": [float(item["timestampMs"]) for item in public_items],
            "targetTimesMs": [float(item["targetTimestampMs"]) for item in public_items],
            "scoreAggregation": aggregation,
        },
    }


@app.get("/health")
def health() -> Dict[str, str]:
    return {"status": "ok", "model": MODEL_PATH}


@app.get("/training-advice/status")
def training_advice_status() -> Dict:
    return get_local_training_advisor().status()


@app.post("/training-advice")
def training_advice(payload: TrainingAdviceRequest) -> Dict:
    return get_local_training_advisor().advise(payload.model_dump())


@app.post("/analyze")
async def analyze(
    video: UploadFile = File(...),
    pro: str = Query("Rory McIlroy", enum=list(PRO_STANDARDS.keys())),
) -> Dict:
    saved_path = await save_upload_file(video, UPLOADED_VIDEO_DIR, "swing.mp4")
    result = analyze_video(saved_path, pro)
    result["uploadedVideoPath"] = saved_path
    return result


@app.post("/pro-reference")
async def import_pro_reference(
    file: UploadFile = File(...),
    pro: str = Query("Rory McIlroy", enum=list(PRO_STANDARDS.keys())),
    mode: str = Query("video", pattern="^(image|video)$"),
) -> Dict:
    default_suffix = ".mp4" if mode == "video" else ".jpg"
    default_name = f"reference{default_suffix}"
    saved_path = await save_upload_file(file, pro_source_media_dir(pro), default_name)
    if mode == "image":
        result = import_reference_images(pro, saved_path, os.path.basename(saved_path))
    else:
        result = import_reference_video(saved_path, pro, os.path.basename(saved_path))
    result["sourceMediaPath"] = saved_path
    return result
