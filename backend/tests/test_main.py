import os
import tempfile
import unittest

import numpy as np

from backend.app import main


class TrackingUpload:
    def __init__(self, payload: bytes, filename: str) -> None:
        self.payload = payload
        self.filename = filename
        self.offset = 0
        self.read_sizes = []

    async def read(self, size: int = -1) -> bytes:
        self.read_sizes.append(size)
        if self.offset >= len(self.payload):
            return b""
        end = len(self.payload) if size < 0 else self.offset + size
        chunk = self.payload[self.offset:end]
        self.offset += len(chunk)
        return chunk


class BackendHelpersTest(unittest.IsolatedAsyncioTestCase):
    @staticmethod
    def sample_pose() -> list[main.Keypoint]:
        coordinates = [
            (0.50, 0.10), (0.48, 0.09), (0.52, 0.09), (0.46, 0.10), (0.54, 0.10),
            (0.40, 0.30), (0.60, 0.30), (0.35, 0.45), (0.65, 0.45),
            (0.32, 0.58), (0.68, 0.58), (0.44, 0.55), (0.56, 0.55),
            (0.43, 0.75), (0.57, 0.75), (0.42, 0.95), (0.58, 0.95),
        ]
        return [main.Keypoint(y=y, x=x, score=0.9) for x, y in coordinates]

    def test_grade_for_score_uses_documented_thresholds(self) -> None:
        self.assertEqual(main.grade_for_score(54.99), "BEGINNER")
        self.assertEqual(main.grade_for_score(55.0), "INTER")
        self.assertEqual(main.grade_for_score(70.0), "ADVANCED")
        self.assertEqual(main.grade_for_score(85.0), "PRO")

    def test_safe_filename_removes_path_components(self) -> None:
        filename = main.safe_filename("../../My Swing.MP4", "swing.mp4")
        self.assertNotIn("..", filename)
        self.assertNotIn("/", filename)
        self.assertNotIn("\\", filename)
        self.assertTrue(filename.endswith("_My_Swing.mp4"))

    def test_normalized_pose_coordinates_are_mapped_through_letterbox(self) -> None:
        image = np.zeros((720, 1280, 3), dtype=np.uint8)
        _, transform = main.letterbox_for_pose(image)

        center = main.map_pose_point_to_source(0.5, 0.5, transform)
        top_left_content = main.map_pose_point_to_source(0.0, transform.pad_y / main.INPUT_SIZE, transform)

        self.assertAlmostEqual(center[0], 0.5, places=3)
        self.assertAlmostEqual(center[1], 0.5, places=3)
        self.assertAlmostEqual(top_left_content[0], 0.0, places=3)
        self.assertAlmostEqual(top_left_content[1], 0.0, places=3)

    def test_pixel_pose_coordinates_are_also_supported(self) -> None:
        image = np.zeros((256, 256, 3), dtype=np.uint8)
        _, transform = main.letterbox_for_pose(image)

        center = main.map_pose_point_to_source(128.0, 128.0, transform)

        self.assertAlmostEqual(center[0], 0.5, places=3)
        self.assertAlmostEqual(center[1], 0.5, places=3)

    def test_short_reference_sequences_cover_the_full_swing(self) -> None:
        positions = main.evenly_spaced_positions(8)

        self.assertEqual(positions[0]["phase"], "P01")
        self.assertEqual(positions[-1]["phase"], "P12")
        self.assertEqual(main.phase_index_for_sequence("P01", 8), 0)
        self.assertEqual(main.phase_index_for_sequence("P12", 8), 7)
        self.assertEqual(len({position["phase"] for position in positions}), 8)

    def test_imported_reference_metadata_cannot_collapse_full_swing_mapping(self) -> None:
        positions = main.get_pro_sequence_ref("Tommy Fleetwood")["positionNames"]

        self.assertEqual([position["phase"] for position in positions], [
            "P01", "P03", "P04", "P06", "P07", "P09", "P10", "P12",
        ])

    def test_circular_angle_distance_handles_wraparound(self) -> None:
        self.assertAlmostEqual(main.circular_angle_distance(179.0, -179.0), 2.0)
        self.assertAlmostEqual(main.circular_angle_distance(-170.0, 170.0), 20.0)

    def test_phase_reference_score_rewards_matching_pose_and_separates_different_pose(self) -> None:
        reference = self.sample_pose()
        reference_bio = main.analyze_biomechanics(reference, 1000, 1000)
        matching = main.score_pose_against_reference(
            reference, 1.0, reference_bio, reference, 1.0, reference_bio,
        )

        changed = [main.Keypoint(kp.y, kp.x, kp.score) for kp in reference]
        changed[9] = main.Keypoint(y=0.25, x=0.72, score=0.9)
        changed[10] = main.Keypoint(y=0.30, x=0.76, score=0.9)
        changed[13] = main.Keypoint(y=0.70, x=0.30, score=0.9)
        changed[15] = main.Keypoint(y=0.88, x=0.22, score=0.9)
        changed_bio = main.analyze_biomechanics(changed, 1000, 1000)
        different = main.score_pose_against_reference(
            changed, 1.0, changed_bio, reference, 1.0, reference_bio,
        )

        self.assertGreaterEqual(matching["total"], 95.0)
        self.assertGreater(matching["total"] - different["total"], 15.0)
        self.assertGreater(matching["details"]["poseSimilarity"], different["details"]["poseSimilarity"])
        self.assertGreater(matching["details"]["jointAngles"], different["details"]["jointAngles"])

    def test_v4_distance_curve_preserves_useful_score_separation(self) -> None:
        near = main.calibrated_distance_score(0.10, 0.025, 0.85, 1.45)
        middle = main.calibrated_distance_score(0.25, 0.025, 0.85, 1.45)
        far = main.calibrated_distance_score(0.50, 0.025, 0.85, 1.45)

        self.assertGreater(near, middle)
        self.assertGreater(middle, far)
        self.assertGreater(near - middle, 15.0)
        self.assertGreater(middle - far, 20.0)

    def test_low_confidence_outlier_has_less_influence_than_reliable_outlier(self) -> None:
        reference = self.sample_pose()
        reference_bio = main.analyze_biomechanics(reference, 1000, 1000)

        low_confidence = [main.Keypoint(kp.y, kp.x, kp.score) for kp in reference]
        low_confidence[9] = main.Keypoint(y=0.12, x=0.92, score=0.11)
        low_bio = main.analyze_biomechanics(low_confidence, 1000, 1000)
        low_score = main.score_pose_against_reference(
            low_confidence, 1.0, low_bio, reference, 1.0, reference_bio,
        )

        reliable = [main.Keypoint(kp.y, kp.x, kp.score) for kp in low_confidence]
        reliable[9] = main.Keypoint(y=0.12, x=0.92, score=0.9)
        reliable_bio = main.analyze_biomechanics(reliable, 1000, 1000)
        reliable_score = main.score_pose_against_reference(
            reliable, 1.0, reliable_bio, reference, 1.0, reference_bio,
        )

        self.assertGreater(low_score["total"], reliable_score["total"])
        self.assertGreater(low_score["details"]["stageReliability"], 50.0)

    def test_sequence_consistency_separates_matching_motion_from_frozen_pose(self) -> None:
        before = self.sample_pose()
        after = [main.Keypoint(kp.y, kp.x, kp.score) for kp in before]
        after[7] = main.Keypoint(y=0.36, x=0.42, score=0.9)
        after[8] = main.Keypoint(y=0.34, x=0.62, score=0.9)
        after[9] = main.Keypoint(y=0.22, x=0.54, score=0.9)
        after[10] = main.Keypoint(y=0.20, x=0.69, score=0.9)
        after[13] = main.Keypoint(y=0.68, x=0.38, score=0.9)
        after[15] = main.Keypoint(y=0.86, x=0.34, score=0.9)

        matching = main.score_pose_transition(before, after, 1.0, before, after, 1.0)
        frozen = main.score_pose_transition(before, before, 1.0, before, after, 1.0)

        self.assertIsNotNone(matching)
        self.assertIsNotNone(frozen)
        self.assertGreaterEqual(matching["score"], 99.0)
        self.assertGreater(matching["score"] - frozen["score"], 15.0)

    def test_position_time_stabilization_prevents_duplicate_or_reversed_nodes(self) -> None:
        stabilized = main.stabilize_position_times(
            [100.0, 100.0, 92.0, 105.0, 800.0],
            duration_ms=1000.0,
        )

        self.assertTrue(all(a < b for a, b in zip(stabilized, stabilized[1:])))
        self.assertGreaterEqual(stabilized[0], 0.0)
        self.assertLessEqual(stabilized[-1], 1000.0)
        bounds = [main.position_time_bounds(stabilized, index, 1000.0) for index in range(len(stabilized))]
        self.assertTrue(all(lower <= time <= upper for time, (lower, upper) in zip(stabilized, bounds)))

    def test_robust_total_prioritizes_key_phase_and_downweights_unreliable_outlier(self) -> None:
        def item(phase: str, score: float, reliability: float) -> dict:
            return {
                "phase": phase,
                "score": {
                    "total": score,
                    "details": {
                        "poseSimilarity": score,
                        "jointAngles": score,
                        "biomechanics": score,
                        "detectionQuality": reliability,
                        "stageReliability": reliability,
                    },
                },
            }

        reliable_outlier = main.aggregate_swing_score([
            item("P01", 90.0, 100.0),
            item("P10", 60.0, 100.0),
            item("P11", 15.0, 100.0),
        ])
        unreliable_outlier = main.aggregate_swing_score([
            item("P01", 90.0, 100.0),
            item("P10", 60.0, 100.0),
            item("P11", 15.0, 10.0),
        ])

        self.assertLess(reliable_outlier["totalScore"], unreliable_outlier["totalScore"])
        self.assertLess(unreliable_outlier["totalScore"], 75.0)
        self.assertGreater(unreliable_outlier["averageReliability"], 60.0)

    def test_score_summary_explains_reliability_and_phase_priorities(self) -> None:
        scores = [82.0, 78.0, 64.0, 76.0, 88.0, 80.0, 73.0, 75.0, 79.0, 84.0, 81.0, 86.0]
        items = []
        for index, score in enumerate(scores):
            items.append({
                "phase": f"P{index + 1:02d}",
                "displayName": f"Phase {index + 1}",
                "chineseName": f"阶段 {index + 1}",
                "positionIndex": index + 1,
                "score": {
                    "total": score,
                    "details": {
                        "poseSimilarity": 78.0,
                        "jointAngles": 76.0,
                        "biomechanics": 74.0,
                        "detectionQuality": 92.0,
                    },
                },
            })

        summary = main.build_score_summary(
            items,
            main.SwingAnchors(1000.0, 3200.0, 3300.0, 4000.0, 5000.0, 0.95),
        )

        self.assertEqual(summary["confidenceLevel"], "高")
        self.assertGreater(summary["confidence"], 90.0)
        self.assertEqual(summary["referenceCoverage"], 1.0)
        self.assertEqual(summary["strongestPhase"]["phase"], "P05")
        self.assertEqual(summary["weakestPhase"]["phase"], "P03")
        self.assertAlmostEqual(summary["phaseSpread"], 24.0)
        self.assertGreater(summary["consistencyScore"], 75.0)

    def test_score_summary_lowers_confidence_without_phase_references(self) -> None:
        items = [{
            "phase": "P01",
            "displayName": "Address",
            "chineseName": "瞄准站位",
            "positionIndex": 1,
            "score": {"total": 60.0, "details": {"xFactor": 70.0}},
        }]

        summary = main.build_score_summary(
            items,
            main.SwingAnchors(0.0, 1000.0, 1100.0, 1500.0, 2000.0, 0.4),
        )

        self.assertEqual(summary["confidenceLevel"], "较低")
        self.assertEqual(summary["referenceCoverage"], 0.0)
        self.assertLess(summary["confidence"], 25.0)

    def test_wrist_trajectory_builds_monotonic_swing_positions(self) -> None:
        samples = []
        for time_ms in range(0, 8001, 100):
            if time_ms < 2000:
                hand_y = 0.62
            elif time_ms < 3600:
                hand_y = 0.62 - (time_ms - 2000) / 1600 * 0.32
            elif time_ms < 4200:
                hand_y = 0.30
            elif time_ms < 4800:
                hand_y = 0.30 + (time_ms - 4200) / 600 * 0.28
            elif time_ms < 5600:
                hand_y = 0.58 - (time_ms - 4800) / 800 * 0.22
            else:
                hand_y = 0.36
            samples.append(
                main.TimelineSample(
                    time_ms=float(time_ms),
                    motion_score=0.5 if 1800 <= time_ms <= 5800 else 0.05,
                    pose_quality=0.9,
                    hand_y=hand_y,
                    shoulder_y=0.45,
                    hip_y=0.62,
                    shoulder_angle=0.0,
                    hip_angle=0.0,
                    valid=True,
                )
            )

        anchors = main.detect_swing_anchors(samples, 8000.0)
        times = main.build_position_times(samples, 8000.0, 12)

        self.assertIsNotNone(anchors)
        self.assertTrue(all(a < b for a, b in zip(times, times[1:])))
        self.assertGreaterEqual(times[5], 3500.0)
        self.assertLessEqual(times[5], 4200.0)
        self.assertGreaterEqual(times[9], 4600.0)
        self.assertLessEqual(times[9], 5000.0)
        self.assertLess(times[-1], 6500.0)

    def test_tempo_analysis_uses_address_top_and_impact(self) -> None:
        tempo = main.build_tempo_analysis(
            main.SwingAnchors(
                address_ms=1000.0,
                top_ms=3400.0,
                transition_ms=3520.0,
                impact_ms=4200.0,
                finish_ms=5100.0,
                confidence=0.95,
            )
        )

        self.assertIsNotNone(tempo)
        self.assertEqual(tempo["backswingMs"], 2400.0)
        self.assertEqual(tempo["downswingMs"], 800.0)
        self.assertEqual(tempo["transitionMs"], 120.0)
        self.assertAlmostEqual(tempo["ratio"], 3.0, places=2)
        self.assertGreaterEqual(tempo["score"], 95.0)
        self.assertEqual(tempo["rating"], "节奏稳定")

    def test_tempo_analysis_reports_rushed_backswing(self) -> None:
        tempo = main.build_tempo_analysis(
            main.SwingAnchors(
                address_ms=1000.0,
                top_ms=2200.0,
                transition_ms=2280.0,
                impact_ms=3000.0,
                finish_ms=3900.0,
                confidence=0.8,
            )
        )

        self.assertIsNotNone(tempo)
        self.assertLess(tempo["ratio"], 2.0)
        self.assertEqual(tempo["rating"], "建议调整")
        self.assertIn("上杆相对偏快", tempo["advice"][0])

    async def test_save_upload_file_streams_large_payload(self) -> None:
        payload = b"a" * (main.UPLOAD_CHUNK_SIZE + 17)
        upload = TrackingUpload(payload, "swing.mp4")

        with tempfile.TemporaryDirectory() as target_dir:
            saved_path = await main.save_upload_file(upload, target_dir, "swing.mp4")
            with open(saved_path, "rb") as saved_file:
                self.assertEqual(saved_file.read(), payload)
            self.assertEqual(os.path.dirname(saved_path), target_dir)

        self.assertGreaterEqual(len(upload.read_sizes), 3)
        self.assertTrue(all(size == main.UPLOAD_CHUNK_SIZE for size in upload.read_sizes))


if __name__ == "__main__":
    unittest.main()
