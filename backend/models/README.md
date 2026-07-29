# Local Training Model

- Model: `Qwen/Qwen2.5-0.5B-Instruct-GGUF`
- File: `qwen2.5-0.5b-instruct-q4_k_m.gguf`
- Quantization: `Q4_K_M`
- Upstream: https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF
- License: Apache License 2.0
- Runtime: official `llama.cpp` (`llama-server`)

This model is used only to verbalize measured swing results and the existing
deterministic drill plan. It does not change phase scores or the session score.
The backend automatically returns rule-based advice when the model cannot run.

The GGUF binary is tracked with Git LFS because it is approximately 491 MB.

SHA-256:
`74A4DA8C9FDBCD15BD1F6D01D621410D31C6FC00986F5EB687824E7B93D7A9DB`
