import os
import re
import asyncio
from typing import Optional, List, Dict, Any
from fastapi import FastAPI, HTTPException, BackgroundTasks, Query
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, HttpUrl
import yt_dlp

app = FastAPI(
    title="Vidora Universal Extractor API",
    description="Universal multi-platform video and audio extraction backend powered by FastAPI and yt-dlp + FFmpeg.",
    version="2.0.0"
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

META_APP_ID = os.getenv("META_APP_ID", "")
META_APP_SECRET = os.getenv("META_APP_SECRET", "")

class ExtractRequest(BaseModel):
    url: str
    format: Optional[str] = "mp4" # mp4, mp3, m4a
    quality: Optional[str] = "720p" # 360p, 480p, 720p, 1080p, 2k, 4k

class ResolveRequest(BaseModel):
    url: str

@app.get("/health")
def health_check():
    return {
        "status": "ok",
        "service": "vidora-universal-extractor",
        "version": "2.0.0",
        "supported_platforms": [
            "YouTube", "Facebook", "Instagram", "TikTok",
            "X (Twitter)", "Pinterest", "Reddit", "Vimeo",
            "Dailymotion", "Twitch", "Snapchat", "Direct Media"
        ]
    }

def detect_platform(url: str) -> str:
    lower = url.lower()
    if "youtube.com" in lower or "youtu.be" in lower:
        return "YouTube"
    if "facebook.com" in lower or "fb.watch" in lower or "fb.gg" in lower:
        return "Facebook"
    if "instagram.com" in lower:
        return "Instagram"
    if "tiktok.com" in lower:
        return "TikTok"
    if "twitter.com" in lower or "x.com" in lower:
        return "X (Twitter)"
    if "pinterest.com" in lower or "pin.it" in lower:
        return "Pinterest"
    if "reddit.com" in lower or "redd.it" in lower:
        return "Reddit"
    if "vimeo.com" in lower:
        return "Vimeo"
    if "dailymotion.com" in lower or "dai.ly" in lower:
        return "Dailymotion"
    if "twitch.tv" in lower:
        return "Twitch"
    if "snapchat.com" in lower:
        return "Snapchat"
    return "Direct Media"

@app.post("/api/v1/resolve")
@app.post("/extract")
def extract_video_info(req: ResolveRequest):
    url = req.url.strip()
    if not url:
        raise HTTPException(status_code=400, detail="URL is required")

    platform = detect_platform(url)

    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "extract_flat": False,
        "skip_download": True,
    }

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(url, download=False)
            if not info:
                raise HTTPException(status_code=404, detail="Could not extract media info from URL")

            title = info.get("title") or info.get("description") or "Vidora Media"
            duration = info.get("duration") or 0
            thumbnail = info.get("thumbnail")
            uploader = info.get("uploader") or info.get("channel") or platform

            formats_raw = info.get("formats", [])
            built_formats = []

            # Determine available qualities
            seen_heights = set()
            for f in formats_raw:
                if f.get("vcodec") != "none" and f.get("url"):
                    h = f.get("height") or 0
                    if h > 0 and h not in seen_heights:
                        seen_heights.add(h)
                        quality_label = "720p"
                        if h >= 2160: quality_label = "4K"
                        elif h >= 1440: quality_label = "2K"
                        elif h >= 1080: quality_label = "1080p"
                        elif h >= 720: quality_label = "720p"
                        elif h >= 480: quality_label = "480p"
                        else: quality_label = "360p"

                        built_formats.append({
                            "quality": quality_label,
                            "downloadUrl": f.get("url"),
                            "fileSizeBytes": f.get("filesize") or f.get("filesize_approx") or -1,
                            "mimeType": "video/mp4",
                            "width": f.get("width") or 0,
                            "height": h,
                        })

            # If no explicit video formats matched, use direct url
            if not built_formats:
                direct_url = info.get("url")
                if direct_url:
                    built_formats.append({
                        "quality": "720p",
                        "downloadUrl": direct_url,
                        "fileSizeBytes": info.get("filesize") or -1,
                        "mimeType": "video/mp4",
                        "width": info.get("width") or 1280,
                        "height": info.get("height") or 720,
                    })

            # Add Audio formats (MP3 / M4A)
            audio_url = info.get("url")
            if audio_url:
                built_formats.append({
                    "quality": "Audio MP3",
                    "downloadUrl": audio_url,
                    "fileSizeBytes = -1",
                    "mimeType": "audio/mpeg",
                    "width": 0,
                    "height": 0,
                })

            return {
                "title": title,
                "author": uploader,
                "durationSeconds": int(duration),
                "thumbnailUrl": thumbnail,
                "sourceDomain": platform,
                "licenseNote": f"Extracted via yt-dlp ({platform})",
                "formats": built_formats,
            }

    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Extraction failed: {str(e)}")

@app.post("/info")
def get_media_info(req: ResolveRequest):
    return extract_video_info(req)

@app.get("/status")
def get_status():
    return {"status": "ready", "active_downloads": 0}
