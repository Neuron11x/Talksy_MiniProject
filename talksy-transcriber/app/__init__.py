# talksy-transcriber package
import os
import sys

# Configure MPLCONFIGDIR before any matplotlib/pyannote imports
_temp_dir = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "tmp", "matplotlib")
os.makedirs(_temp_dir, exist_ok=True)
os.environ["MPLCONFIGDIR"] = _temp_dir

# Register isolated NVIDIA CUDA/cuDNN DLL directories on Windows
if sys.platform == "win32":
    site_packages = os.path.join(sys.prefix, "Lib", "site-packages")
    nvidia_dir = os.path.join(site_packages, "nvidia")
    if os.path.isdir(nvidia_dir):
        for sub in os.listdir(nvidia_dir):
            bin_dir = os.path.join(nvidia_dir, sub, "bin")
            if os.path.isdir(bin_dir):
                try:
                    os.add_dll_directory(bin_dir)
                except Exception:
                    pass
                if bin_dir not in os.environ.get("PATH", ""):
                    os.environ["PATH"] = bin_dir + os.pathsep + os.environ.get("PATH", "")
