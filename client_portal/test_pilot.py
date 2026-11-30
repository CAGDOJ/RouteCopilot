import os
import tempfile
import unittest
from fastapi.testclient import TestClient
import pilot

class ConfirmationTest(unittest.TestCase):
    def test_flow(self):
        with tempfile.TemporaryDirectory() as path:
            pilot.DB_PATH = path + "/test.sqlite3"
            os.environ["RC_PILOT_KEY"] = "x" * 40
            key = {"Authorization": "Bearer " + "x" * 40}
            token = "a" * 64
            client = TestClient(pilot.app)
            self.assertEqual(client.post("/v2/prepare",json={"tokens":[token]}).status_code,401)
            self.assertEqual(client.post("/v2/prepare",headers=key,json={"tokens":[token]}).status_code,200)
            self.assertEqual(client.get("/c/"+token).status_code,200)
            self.assertEqual(client.post("/v2/answer/"+token,json={"choice":"HANDS"}).status_code,200)
            response = client.post("/v2/responses",headers=key,json={"tokens":[token]}).json()
            self.assertEqual(response["responses"][token]["choice"],"HANDS")
            self.assertEqual(client.get("/c/"+"b"*64).status_code,404)
