import unittest

from app.messaging.topics import heartbeat_topic, vision_topic


class TopicTest(unittest.TestCase):
    def test_builds_expected_topics(self) -> None:
        self.assertEqual(
            vision_topic("e205"), "smartfishtank/e205/vision"
        )
        self.assertEqual(
            heartbeat_topic("e205"), "smartfishtank/e205/heartbeat"
        )

    def test_rejects_mqtt_wildcards(self) -> None:
        with self.assertRaises(ValueError):
            vision_topic("+")


if __name__ == "__main__":
    unittest.main()

