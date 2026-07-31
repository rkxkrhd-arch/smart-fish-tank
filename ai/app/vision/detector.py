"""YOLO26n model wrapper."""

from __future__ import annotations

from pathlib import Path
from typing import Any


class YoloDetector:
    def __init__(
        self,
        model_path: str | Path,
        *,
        confidence: float,
        image_size: int,
        class_id: int,
        device: str | None = None,
    ) -> None:
        path = Path(model_path)
        if not path.exists():
            raise FileNotFoundError(
                f"Model not found: {path}. Place best.pt or best.engine in ai/models."
            )

        try:
            from ultralytics import YOLO
        except ImportError as exc:
            raise RuntimeError(
                "Ultralytics is required and should be supplied by the Jetson image"
            ) from exc

        self._model = YOLO(str(path))
        self.confidence = confidence
        self.image_size = image_size
        self.class_id = class_id
        self.device = device

    def track(self, frame: Any, *, tracker_config: str) -> Any:
        kwargs: dict[str, Any] = {
            "source": frame,
            "persist": True,
            "tracker": tracker_config,
            "conf": self.confidence,
            "imgsz": self.image_size,
            "classes": [self.class_id],
            "verbose": False,
        }
        if self.device is not None:
            kwargs["device"] = self.device
        return self._model.track(**kwargs)

