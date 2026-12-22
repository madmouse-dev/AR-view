"""Convert the selected BlenderKit HDRI maps into equirectangular LDR assets."""
import pathlib

import bpy


ROOT = pathlib.Path(r"C:\ai harness\ar-cardboard")
OUT = ROOT / "app" / "src" / "main" / "assets" / "environment"
HDRI_ROOT = pathlib.Path(r"C:\Users\mihail\blenderkit_data\hdrs")

SOURCES = [
    HDRI_ROOT / "green-mountains-_71239016-be8a-4263-bede-897e0904ead0" /
    "green-mountains-cloudy-sky_4K_3a99b636-54cc-4970-ae73-f5ff333564b2.exr",
    HDRI_ROOT / "pink-sunset-sky-_7daa4d7f-f975-488f-942a-ada5dc7d818c" /
    "pink-sunset-sky-evening-twilight-aerial_2K_43fa5fe9-5c83-4f63-9dfb-c2257f44efee.exr",
    HDRI_ROOT / "beautiful-clouds_9f7cac0c-e47b-4f8c-be08-f29549cdcbab" /
    "beautiful-clouds-reflecting-the-sea_8K_b161eef3-5bc7-460c-b5db-4023282a20e6.exr",
    HDRI_ROOT / "garden-summer-da_fd51a388-fb25-4583-a4c7-551e0f7c5ba5" /
    "garden-summer-day-only-fence_8K_490f74e4-ad97-4817-8c42-f67007e26b36.exr",
    HDRI_ROOT / "whipple-creek-re_593443b6-90f6-4351-9a3b-4a742539a4c0" /
    "whipple-creek-regional-park-04_2K_cde8c44e-1d2c-493f-a1d7-0e8d3469b3d1.exr",
    HDRI_ROOT / "space_b309554b-9daa-48a9-a71a-b5bf9b77be03" /
    "space_4K_cfb6bce1-e40f-460c-8c3e-937fc6dd71b5.exr",
]


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    scene = bpy.context.scene
    scene.view_settings.view_transform = "Standard"
    scene.view_settings.look = "None"
    scene.view_settings.exposure = 0.0
    scene.view_settings.gamma = 1.0
    scene.render.image_settings.file_format = "JPEG"
    scene.render.image_settings.color_mode = "RGB"
    scene.render.image_settings.quality = 88

    for index, source in enumerate(SOURCES):
        if not source.exists():
            raise RuntimeError("Missing HDRI: " + str(source))
        image = bpy.data.images.load(str(source), check_existing=False)
        try:
            image.scale(2048, 1024)
            destination = OUT / ("map_%d.jpg" % index)
            image.save_render(str(destination), scene=scene)
            print("ENVMAP", index, destination, image.size[:])
        finally:
            bpy.data.images.remove(image)


main()
