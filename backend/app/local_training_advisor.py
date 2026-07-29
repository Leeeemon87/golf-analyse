"""Local, optional LLM enhancement for golf training recommendations.

The posture/tempo analysis remains deterministic. This module only turns those
measured results and the existing rule-based drills into concise coaching text.
If the GGUF model or runtime is unavailable, callers receive the same drills as
a safe fallback instead of losing the training-plan feature.
"""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Dict, List


MODEL_ID = "Qwen/Qwen2.5-0.5B-Instruct-GGUF"
MODEL_FILE_NAME = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
MODEL_DISPLAY_NAME = "Qwen2.5-0.5B-Instruct Q4_K_M"
DEFAULT_MODEL_PATH = (
    Path(__file__).resolve().parents[1] / "models" / MODEL_FILE_NAME
)


class LocalTrainingAdvisor:
    """Lazily loads one CPU GGUF model and serializes inference calls."""

    def __init__(self, model_path: str | os.PathLike[str] | None = None) -> None:
        configured_path = model_path or os.environ.get("GOLF_TRAINING_MODEL_PATH")
        self.model_path = Path(configured_path or DEFAULT_MODEL_PATH).resolve()
        self.server_url = os.environ.get(
            "GOLF_LLAMA_SERVER_URL", "http://127.0.0.1:8091"
        ).rstrip("/")
        self.server_path = os.environ.get("GOLF_LLAMA_SERVER_PATH")
        self._server_process: subprocess.Popen[Any] | None = None
        self._load_error: str | None = None
        self._load_lock = threading.Lock()
        self._inference_lock = threading.Lock()

    def status(self) -> Dict[str, Any]:
        runtime_path = self._resolve_server_path()
        server_ready = self._server_is_ready(timeout=0.25)
        model_present = self.model_path.is_file()
        return {
            "available": bool(runtime_path) and model_present,
            "loaded": server_ready,
            "model": MODEL_DISPLAY_NAME,
            "modelId": MODEL_ID,
            "modelPath": str(self.model_path),
            "modelPresent": model_present,
            "runtimeAvailable": bool(runtime_path),
            "runtimePath": runtime_path,
            "serverUrl": self.server_url,
            "loadError": self._load_error,
        }

    def advise(self, payload: Dict[str, Any]) -> Dict[str, Any]:
        started = time.perf_counter()
        try:
            self._ensure_server()
            messages = self._build_messages(payload)
            with self._inference_lock:
                response = self._post_json(
                    "/v1/chat/completions",
                    {
                        "messages": messages,
                        "max_tokens": 128,
                        "temperature": 0.0,
                        "seed": 20260729,
                        "response_format": {
                            "type": "json_schema",
                            "json_schema": {
                                "name": "golf_training_advice",
                                "strict": True,
                                "schema": {
                                    "type": "object",
                                    "properties": {
                                        "summary": {
                                            "type": "string",
                                            "maxLength": 35,
                                        },
                                        "focusReasons": {
                                            "type": "array",
                                            "minItems": 1,
                                            "maxItems": 2,
                                            "items": {
                                                "type": "string",
                                                "maxLength": 30,
                                            },
                                        },
                                    },
                                    "required": [
                                        "summary",
                                        "focusReasons",
                                    ],
                                },
                            },
                        },
                        "stream": False,
                    },
                    timeout=90.0,
                )
            raw_content = response["choices"][0]["message"]["content"]
            parsed = self._parse_response(raw_content)
            parsed = self._ground_response(parsed, payload)
            self._load_error = None
            return {
                **parsed,
                "generator": "local-llm",
                "model": MODEL_DISPLAY_NAME,
                "modelId": MODEL_ID,
                "inferenceMs": round((time.perf_counter() - started) * 1000.0, 1),
                "fallbackReason": None,
            }
        except Exception as exc:
            self._load_error = self._concise_error(exc)
            return self._fallback_response(
                payload,
                reason=self._load_error,
                elapsed_ms=(time.perf_counter() - started) * 1000.0,
            )

    def _ensure_server(self) -> None:
        if not self.model_path.is_file():
            raise FileNotFoundError(f"GGUF model not found: {self.model_path}")
        if self._server_is_ready(timeout=0.4):
            return
        with self._load_lock:
            if self._server_is_ready(timeout=0.4):
                return
            server_path = self._resolve_server_path()
            if not server_path:
                raise RuntimeError(
                    "llama-server was not found; install it with "
                    "'winget install --id ggml.llamacpp --source winget'"
                )
            thread_count = max(2, min(8, (os.cpu_count() or 4) - 2))
            port = urllib.parse.urlparse(self.server_url).port or 8091
            command = [
                server_path,
                "--model",
                str(self.model_path),
                "--host",
                "127.0.0.1",
                "--port",
                str(port),
                "--ctx-size",
                "1024",
                "--batch-size",
                "512",
                "--threads",
                str(thread_count),
                "--gpu-layers",
                "0",
                "--parallel",
                "1",
                "--jinja",
                "--no-webui",
            ]
            creation_flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            self._server_process = subprocess.Popen(
                command,
                stdin=subprocess.DEVNULL,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                creationflags=creation_flags,
            )
            deadline = time.monotonic() + 45.0
            while time.monotonic() < deadline:
                if self._server_process.poll() is not None:
                    raise RuntimeError(
                        f"llama-server exited with code {self._server_process.returncode}"
                    )
                if self._server_is_ready(timeout=0.4):
                    self._load_error = None
                    return
                time.sleep(0.3)
            raise TimeoutError("llama-server did not become ready within 45 seconds")

    def _resolve_server_path(self) -> str | None:
        if self.server_path and Path(self.server_path).is_file():
            return str(Path(self.server_path).resolve())
        discovered = shutil.which("llama-server") or shutil.which("llama-server.exe")
        if discovered:
            return discovered
        local_app_data = os.environ.get("LOCALAPPDATA")
        if local_app_data:
            package_root = (
                Path(local_app_data) / "Microsoft" / "WinGet" / "Packages"
            )
            matches = sorted(
                package_root.glob("ggml.llamacpp_*/*llama-server.exe")
            )
            if matches:
                return str(matches[-1].resolve())
        return None

    def _server_is_ready(self, timeout: float) -> bool:
        try:
            response = self._get_json("/health", timeout=timeout)
            return response.get("status") == "ok"
        except (OSError, ValueError, urllib.error.URLError):
            return False

    def _get_json(self, path: str, timeout: float) -> Dict[str, Any]:
        request = urllib.request.Request(
            f"{self.server_url}{path}",
            headers={"Accept": "application/json"},
        )
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return json.loads(response.read().decode("utf-8"))

    def _post_json(
        self,
        path: str,
        payload: Dict[str, Any],
        timeout: float,
    ) -> Dict[str, Any]:
        request = urllib.request.Request(
            f"{self.server_url}{path}",
            data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
            headers={
                "Accept": "application/json",
                "Content-Type": "application/json; charset=utf-8",
            },
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return json.loads(response.read().decode("utf-8"))

    @staticmethod
    def _build_messages(payload: Dict[str, Any]) -> List[Dict[str, str]]:
        compact_payload = {
            "sessionScore": payload.get("sessionScore"),
            "tempo": payload.get("tempo"),
            "weakPhases": sorted(
                payload.get("phases") or [],
                key=lambda item: float(item.get("score", 100.0)),
            )[:3],
            "ruleBasedExercises": (payload.get("exercises") or [])[:3],
        }
        system_prompt = (
            "你是高尔夫练习助手。只使用输入的二维姿态、节奏和规则动作；"
            "不要编造速度、球路、伤病或医疗结论。输出简洁中文 JSON。"
        )
        user_prompt = (
            "输出一句训练重点 summary（≤35字）和 1-2 条 focusReasons（每条≤30字），"
            "按最低分阶段排序。不要重写动作步骤；动作由规则计划提供。\n"
            + json.dumps(compact_payload, ensure_ascii=False, separators=(",", ":"))
        )
        return [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ]

    @staticmethod
    def _parse_response(raw_content: str) -> Dict[str, Any]:
        content = raw_content.strip()
        if content.startswith("```"):
            content = content.removeprefix("```json").removeprefix("```")
            content = content.removesuffix("```").strip()
        data = json.loads(content)
        summary = str(data.get("summary", "")).strip()[:120]
        focus_reasons = [
            str(reason).strip()[:70]
            for reason in (data.get("focusReasons") or [])[:2]
            if str(reason).strip()
        ]
        if not summary or not focus_reasons:
            raise ValueError("Model response did not contain usable structured advice")
        return {
            "summary": summary,
            "focusReasons": focus_reasons,
        }

    @staticmethod
    def _ground_response(
        parsed: Dict[str, Any],
        payload: Dict[str, Any],
    ) -> Dict[str, Any]:
        """Keeps generated prose tied to tested drills and adds concrete dosage."""
        exercises = payload.get("exercises") or []
        phases = sorted(
            payload.get("phases") or [],
            key=lambda item: float(item.get("score", 100.0)),
        )
        grounded = []
        focus_reasons = parsed.get("focusReasons") or []
        for index, exercise in enumerate(exercises[:2]):
            generated_reason = (
                str(focus_reasons[index]).strip()
                if index < len(focus_reasons)
                else ""
            )
            reason = (
                generated_reason
                if len(generated_reason) >= 6
                and generated_reason[-1] in "。！？.!?"
                else str(exercise.get("reason") or "")
            )[:70]
            grounded.append(
                {
                    "title": str(exercise.get("title") or "关键阶段练习")[:40],
                    "action": str(
                        exercise.get("instructions")
                        or "以 50% 速度完成 8 次空挥。"
                    )[:90],
                    "reason": reason,
                }
            )
        summary = parsed["summary"]
        if (
            "focusReasons" in summary
            or "训练重点" in summary
            or summary.startswith("输出")
        ):
            if phases:
                weakest = phases[0]
                summary = (
                    f"先改善{weakest.get('chineseName') or weakest.get('displayName')}"
                    f"（{float(weakest.get('score', 0.0)):.0f}分），再巩固动作顺序。"
                )
            else:
                summary = "先完成最低分阶段练习，再按相同机位重新录制验证。"
        return {
            "summary": summary,
            "recommendations": grounded,
            "safetyNote": "练习前充分热身；如有疼痛请立即停止。本建议仅供训练参考。",
        }

    @staticmethod
    def _fallback_response(
        payload: Dict[str, Any],
        reason: str,
        elapsed_ms: float,
    ) -> Dict[str, Any]:
        exercises = payload.get("exercises") or []
        recommendations = []
        for item in exercises[:3]:
            recommendations.append(
                {
                    "title": str(item.get("title") or "关键阶段慢动作复盘")[:40],
                    "action": str(
                        item.get("instructions")
                        or "以半速完成 8 次空挥，在目标位置停顿并检查平衡。"
                    )[:90],
                    "reason": str(
                        item.get("reason")
                        or "该阶段是本轮分析中优先提升的动作。"
                    )[:70],
                }
            )
        if not recommendations:
            recommendations.append(
                {
                    "title": "半速动作复盘",
                    "action": "以 50% 速度完成 8 次空挥，在关键位置停顿 2 秒。",
                    "reason": "当前缺少足够的阶段数据，先建立稳定动作顺序。",
                }
            )
        return {
            "summary": "本地小模型暂未完成推理，已立即采用确定性训练计划。",
            "recommendations": recommendations,
            "safetyNote": "练习前充分热身；如有疼痛请立即停止。本建议仅供训练参考。",
            "generator": "rule-fallback",
            "model": MODEL_DISPLAY_NAME,
            "modelId": MODEL_ID,
            "inferenceMs": round(elapsed_ms, 1),
            "fallbackReason": reason,
        }

    @staticmethod
    def _concise_error(exc: Exception) -> str:
        message = " ".join(str(exc).split())
        return f"{type(exc).__name__}: {message}"[:240]


_ADVISOR = LocalTrainingAdvisor()


def get_local_training_advisor() -> LocalTrainingAdvisor:
    return _ADVISOR
