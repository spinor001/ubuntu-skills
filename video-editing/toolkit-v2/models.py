"""Provision local CPU models separately from the editor and media files."""
import hashlib
from pathlib import Path
import shutil
import tempfile
from urllib.request import urlopen

ROOT = Path.home() / '.local/share/video-editing'
NAME = '955717e8-8726e21a.th'
SHA256 = '8726e21a993978c7ba086d3872e7608d7d5bfca646ca4aca459ffda844faa8b4'


def verify(path):
    if hashlib.sha256(path.read_bytes()).hexdigest() != SHA256:
        raise ValueError(f'Demucs checksum mismatch: {path}')


def install():
    repo = ROOT / 'htdemucs'
    repo.mkdir(parents=True, exist_ok=True)
    target = repo / NAME
    if target.exists():
        verify(target)
    else:
        with tempfile.TemporaryDirectory(dir=repo) as tmp:
            part = Path(tmp) / NAME
            with urlopen('https://dl.fbaipublicfiles.com/demucs/hybrid_transformer/' + NAME,
                         timeout=120) as response, part.open('wb') as f:
                shutil.copyfileobj(response, f)
            verify(part)
            part.replace(target)
    (repo / 'htdemucs.yaml').write_text("models: ['955717e8']\n")
    folder = ROOT / 'whisper-small'
    files = ['config.json', 'model.bin', 'tokenizer.json', 'vocabulary.txt']
    if not all((folder / name).is_file() for name in files):
        from huggingface_hub import snapshot_download
        snapshot_download('Systran/faster-whisper-small', local_dir=folder, allow_patterns=files)
    from faster_whisper import WhisperModel
    WhisperModel(str(folder), device='cpu', compute_type='int8', local_files_only=True)
    print(f'Models ready in {ROOT}')


if __name__ == '__main__':
    install()
