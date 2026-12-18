# Rewrites the melspectrogram model's input shape from [1, 1] to [1, 1760] in place,
# so LiteRT can allocate it when the Interpreter is constructed.
import sys, struct, flatbuffers, tflite
path = sys.argv[1]
buf = bytearray(open(path, 'rb').read())
model = tflite.Model.GetRootAsModel(buf, 0)
sg = model.Subgraphs(0)
t = sg.Tensors(sg.Inputs(0))
print('name', t.Name(), 'shape', t.ShapeAsNumpy(), 'sig', t.ShapeSignatureAsNumpy() if t.ShapeSignatureLength() else None)
o = flatbuffers.number_types.UOffsetTFlags.py_type(t._tab.Offset(4))  # field 0: shape
vec = t._tab.Vector(o)
assert t.ShapeLength() == 2 and struct.unpack_from('<ii', buf, vec) == (1, 1)
struct.pack_into('<ii', buf, vec, 1, 1760)
open(path, 'wb').write(buf)
t = tflite.Model.GetRootAsModel(buf, 0).Subgraphs(0).Tensors(sg.Inputs(0))
print('patched shape', t.ShapeAsNumpy())
