#!/usr/bin/env python3
# Repairs AdaptivePhotoNet's published int8 file: its 8-bit steps between the layers ruin the scene scores (a close-up
# of a face scored 0.00 for "face"). This takes those steps out, and puts back the ReLUs the quantizer had folded into
# them (the ones whose range starts at 0). The 8-bit weights stay as they are, so the file stays small.
# Needs `pip install onnx`; the input is adaptive_photo_mobile_int8_qdq.onnx (sha256 ebfd37c2...a95d) from
# https://github.com/phiiggfdg/adaptive-retouch-6m-onnx (Apache-2.0).
#   photonet_graph.py adaptive_photo_mobile_int8_qdq.onnx mainapp/src/main/assets/light/photonet.onnx
import sys, onnx
from onnx import helper, numpy_helper

model = onnx.load(sys.argv[1])
graph = model.graph
values = {i.name: i for i in graph.initializer}
steps = {n.output[0]: n for n in graph.node if n.op_type == 'QuantizeLinear'}
instead = {}  # the output of a removed pair -> what to read now
nodes = []
for node in graph.node:
    if node.op_type == 'QuantizeLinear':
        continue
    step = steps.get(node.input[0]) if node.op_type == 'DequantizeLinear' else None
    if step is None:
        nodes.append(node)
        continue
    source = step.input[0]
    if numpy_helper.to_array(values[step.input[2]]).item() == -128:
        nodes.append(helper.make_node('Relu', [source], [node.output[0] + '_relu']))
        source = node.output[0] + '_relu'
    instead[node.output[0]] = source


def read(name):
    while name in instead:
        name = instead[name]
    return name


for node in nodes:
    for i, name in enumerate(node.input):
        node.input[i] = read(name)
nodes += [helper.make_node('Identity', [read(o.name)], [o.name]) for o in graph.output]
used = {name for node in nodes for name in node.input}
kept = [i for i in graph.initializer if i.name in used]
del graph.node[:], graph.initializer[:], graph.value_info[:]
graph.node.extend(nodes)
graph.initializer.extend(kept)
onnx.checker.check_model(model, full_check=True)
onnx.save(model, sys.argv[2])
