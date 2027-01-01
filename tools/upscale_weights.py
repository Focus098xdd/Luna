#!/usr/bin/env python3
# Makes the weights of LunaLight's upscaler from the two published files of Real-ESRGAN's small model for any photo:
# mixed half and half, as the authors' own program does by default, so that some of the noise goes and the texture stays.
# They come out as half precision numbers in the order Upscaler.java and upscale_step.frag use them.
# Needs `pip install numpy torch`; the inputs are from https://github.com/xinntao/Real-ESRGAN/releases/tag/v0.2.5.0
# (BSD-3-Clause): realesr-general-x4v3.pth (sha256 8dc7edb9...6292), realesr-general-wdn-x4v3.pth (sha256 1641f8c4...9dca).
#   upscale_weights.py realesr-general-x4v3.pth realesr-general-wdn-x4v3.pth mainapp/src/main/assets/light/upscale.weights
import sys, numpy, torch

clean, noisy = (torch.load(path, map_location='cpu', weights_only=True)['params'] for path in sys.argv[1:3])
model = {name: (clean[name] * 0.5 + noisy[name] * 0.5).numpy() for name in clean}
numbers = []
slope = numpy.ones(4)  # what a layer's negative results are multiplied with, once the next layer reads them
for layer in range(0, 67, 2):  # body.0, body.2, ...: the convolutions, each with its PReLU after it
    weights, bias = model[f'body.{layer}.weight'], model[f'body.{layer}.bias']
    if layer == 0:  # the photo has red, green and blue; a pixel holds four
        weights = numpy.concatenate([weights, numpy.zeros((len(weights), 1, 3, 3))], 1)
    numbers.append(slope)
    for group in range(0, len(weights), 16):  # as many as one drawing can write
        numbers.append(bias[group:group + 16])
        # neighbour, four numbers read, four numbers written, then a matrix column by column
        numbers.append(weights[group:group + 16].reshape(4, 4, -1, 4, 9).transpose(4, 2, 0, 3, 1).ravel())
    slope = model.get(f'body.{layer + 1}.weight')
numpy.concatenate(numbers).astype('<f2').tofile(sys.argv[3])
