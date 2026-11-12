# Pixel history for a RenderDoc capture, run inside qrenderdoc (its Python has the renderdoc module):
#   RD_CAPTURE=cap.rdc RD_PIXELS="x,y;x,y" RD_OUT=out.txt qrenderdoc --python tools/renderdoc/pixel_history.py
# For each pixel (screenshot coordinates: x right, y down) of the level's colour target (the texture most indexed draws
# render into: the level's geometry, before the post passes): every draw that touched it (event, name, primitive, passed or why not, the colour written); for the last that
# passed, its primitive's corners as the last geometry stage left them (pixels). RenderDocCapture makes the captures.
# Unverified (2026-11-12): on groundAroundHole's captures the level's indexed draws never show in the history (only the
# clear, a blit and the post passes), RD_FLIP or not: the captured frame may not be the screenshot's, or pixel history
# may not follow draws through tessellation and geometry stages on Mesa. Check in the UI (./gradlew startRenderDocUI).
import os
import struct
import sys

import renderdoc as rd

out = open(os.environ["RD_OUT"], "w")


def say(*parts):
    out.write(" ".join(str(p) for p in parts) + "\n")
    out.flush()


def main():
    cap = rd.OpenCaptureFile()
    if cap.OpenFile(os.environ["RD_CAPTURE"], "", None) != rd.ResultCode.Succeeded:
        say("couldn't open", os.environ["RD_CAPTURE"])
        return
    result, ctrl = cap.OpenCapture(rd.ReplayOptions(), None)
    if result != rd.ResultCode.Succeeded:
        say("couldn't replay:", result)
        return
    names = {}
    targets = {}

    def walk(actions):
        for a in actions:
            names[a.eventId] = a.GetName(ctrl.GetStructuredFile())
            # (Indexed draws only: the level's geometry; the post passes and blits that follow it draw arrays.)
            if a.flags & rd.ActionFlags.Drawcall and a.flags & rd.ActionFlags.Indexed:
                t = a.outputs[0]
                if t != rd.ResourceId.Null():
                    targets[t] = targets.get(t, 0) + 1
            walk(a.children)

    walk(ctrl.GetRootActions())
    target = max(targets, key=targets.get)
    tex = next(t for t in ctrl.GetTextures() if t.resourceId == target)
    say("level target", target, tex.width, "x", tex.height, "drawn by", targets[target], "draws")
    flip = os.environ.get("RD_FLIP", "1") == "1"
    for pair in os.environ["RD_PIXELS"].split(";"):
        x, y = (int(v) for v in pair.split(","))
        ty = tex.height - 1 - y if flip else y
        say("\n== pixel", x, y)
        last = None
        for m in ctrl.PixelHistory(target, x, ty, rd.Subresource(0, 0, 0), rd.CompType.Typeless):
            why = "passed" if m.Passed() else ",".join(k for k in ("depthTestFailed", "shaderDiscarded", "backfaceCulled", "scissorClipped", "stencilTestFailed", "depthClipped") if getattr(m, k, False))
            col = m.postMod.col.floatValue
            say("  event", m.eventId, names.get(m.eventId, "?")[:60], "prim", m.primitiveID, why, "rgb %.2f %.2f %.2f" % (col[0], col[1], col[2]))
            if m.Passed() and m.primitiveID != 0xFFFFFFFF:
                last = m
        if last is None:
            continue
        ctrl.SetFrameEvent(last.eventId, True)
        for stage in (rd.MeshDataStage.GSOut, rd.MeshDataStage.VSOut):
            mesh = ctrl.GetPostVSData(0, 0, stage)
            if mesh.vertexResourceId == rd.ResourceId.Null() or mesh.numIndices == 0:
                continue
            data = ctrl.GetBufferData(mesh.vertexResourceId, mesh.vertexByteOffset, 0)
            corners = []
            for k in range(3):
                i = 3 * last.primitiveID + k
                if (i + 1) * mesh.vertexByteStride > len(data):
                    break
                px, py, pz, pw = struct.unpack_from("4f", data, i * mesh.vertexByteStride)
                if pw != 0.0:
                    corners.append("(%.0f, %.0f, z %.4f, w %.2f)" % ((px / pw * 0.5 + 0.5) * tex.width, (0.5 - py / pw * 0.5) * tex.height, pz / pw, pw))
            say("  last passing primitive's corners after", stage, ":", " ".join(corners))
            break
    ctrl.Shutdown()
    cap.Shutdown()


try:
    main()
except Exception as e:
    import traceback
    say("error:", traceback.format_exc())
out.close()
sys.exit(0)
