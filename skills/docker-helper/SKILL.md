---
name: docker-helper
description: Write and debug Dockerfiles and compose setups. Use when the user is containerizing an app.
---

# Docker Helper

Containerize an app with images that build fast and run safely.

## When to use
- The user needs a Dockerfile or docker-compose config
- A container build is slow, fat, or failing

## How to do it
1. Pick a minimal base image and pin its version
2. Layer for cache hits: manifest install first, source copy last
3. Run as a non-root user and expose only needed ports
4. Handle signals with proper init or exec form ENTRYPOINT
5. Add a .dockerignore that excludes git, caches, and secrets

## Output
A Dockerfile plus compose file if needed, with notes on build and run commands.

## Tips
- Never bake secrets into layers — mount them at runtime
- Multi-stage builds keep compilers out of production images
