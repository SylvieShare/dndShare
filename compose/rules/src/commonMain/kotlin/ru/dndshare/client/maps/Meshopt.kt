package ru.dndshare.client.maps

// Kotlin port of the scalar meshoptimizer v1.0 decoders by Arseny Kapoulkine (MIT).
// The full license travels with the app in files/licenses/meshoptimizer.txt.
internal object Meshopt {
    private const val MaxBytes = 16 * 1024 * 1024
    private val bits0 = intArrayOf(0,2,4,8)
    private val bits1 = intArrayOf(0,1,2,4,8)

    private class Reader(val data: ByteArray, var cursor: Int, val end: Int) {
        fun byte(at: Int) = data[at].toInt() and 255
        fun reserve(length: Int): Int {
            require(length in 0..(end-cursor))
            val pos = cursor
            cursor += length
            return pos
        }
        fun next() = byte(reserve(1))
        fun variable(): Int {
            var result = 0
            for (shift in 0..28 step 7) {
                val octet = next()
                result = result or ((octet and 127) shl shift)
                if (octet < 128) return result
            }
            error("Invalid meshopt variable integer")
        }
    }

    private fun unzigzag(value: Int) = (value ushr 1) xor -(value and 1)
    private fun ByteArray.store(at: Int, size: Int, value: Int) {
        for (i in 0 until size) this[at+i] = (value ushr (8*i)).toByte()
    }
    private fun ByteArray.word(at: Int,size: Int,step: Int = 1): Int {
        var result = 0
        for (i in 0 until size) result = result or ((this[at+i*step].toInt() and 255) shl (8*i))
        return result
    }

    fun decode(
        bytes: ByteArray, start: Int, length: Int, count: Int, stride: Int, mode: String, filter: String,
    ): ByteArray {
        require(start >= 0 && length > 0 && start.toLong()+length <= bytes.size)
        require(count in 1..1_000_000 && stride in 1..256 && count.toLong()*stride <= MaxBytes)
        val header = bytes[start].toInt() and 255
        val version = header and 15
        require(version <= 1)
        val output = ByteArray(count*stride)
        val end = start+length
        when (mode) {
            "TRIANGLES" -> {
                require((header and 240) == 224 && count%3 == 0 && (stride == 2 || stride == 4))
                val reader = Reader(bytes,start+1,end-16)
                triangles(reader,output,version,count,stride)
                require(reader.cursor == reader.end)
            }
            "INDICES" -> {
                require((header and 240) == 208 && (stride == 2 || stride == 4))
                val reader = Reader(bytes,start+1,end-4)
                val previous = IntArray(2)
                for (i in 0 until count) {
                    val code = reader.variable()
                    val channel = code and 1
                    previous[channel] += unzigzag(code ushr 1)
                    output.store(i*stride,stride,previous[channel])
                }
                require(reader.cursor == reader.end)
            }
            "ATTRIBUTES" -> {
                require((header and 240) == 160 && stride%4 == 0)
                val tail = stride + if (version == 1) stride/4 else 0
                val padding = maxOf(tail,if (version == 0) 32 else 24)
                require(length >= padding+1)
                val reader = Reader(bytes,start+1,end-padding)
                attributes(reader,output,version,end-tail,count,stride)
                require(reader.cursor == reader.end)
            }
            else -> error("Unsupported meshopt mode")
        }
        when (filter) {
            "", "NONE" -> Unit
            "EXPONENTIAL" -> {
                require(mode == "ATTRIBUTES")
                for (at in output.indices step 4) {
                    val v = output.word(at,4)
                    val exponent = (v shr 24) + 127
                    val mantissa = (v shl 8) shr 8
                    val decoded = Float.fromBits(exponent shl 23)*mantissa
                    require(decoded.isFinite())
                    output.store(at,4,decoded.toBits())
                }
            }
            else -> error("Unsupported meshopt position filter")
        }
        return output
    }

    private fun triangles(r: Reader,output: ByteArray,version: Int,count: Int,stride: Int) {
        val codes = r.reserve(count/3)
        val vertices = IntArray(16) { -1 }
        val left = IntArray(16) { -1 }
        val right = IntArray(16) { -1 }
        var edge = 0
        var head = 0
        var next = 0
        var last = 0
        fun push(index: Int, advance: Boolean = true) {
            vertices[head] = index
            if (advance) head = (head+1) and 15
        }
        fun connect(x: Int,y: Int) {
            left[edge] = x; right[edge] = y
            edge = (edge+1) and 15
        }
        fun delta(): Int { last += unzigzag(r.variable()); return last }
        for (i in 0 until count/3) {
            val code = r.byte(codes+i)
            val a: Int
            val b: Int
            val c: Int
            if (code < 240) {
                val slot = (edge-1-(code ushr 4)) and 15
                a = left[slot]
                b = right[slot]
                val index = code and 15
                val limit = if (version == 0) 15 else 13
                c = when {
                    index == 0 -> next++
                    index < limit -> vertices[(head-1-index) and 15]
                    index == 15 -> delta()
                    else -> { last += index - (index xor 3); last }
                }
                push(c,index == 0 || index >= limit)
            } else {
                val explicit = code >= 254
                val aux = if (explicit) r.next() else r.byte(r.end+(code and 15))
                if (explicit && aux == 0) next = 0
                val ib = aux ushr 4
                val ic = aux and 15
                fun index(v: Int) = when {
                    v == 0 -> next++
                    v == 15 && explicit -> delta()
                    else -> vertices[(head-v) and 15]
                }
                a = if (code == 255) delta() else next++
                b = index(ib)
                c = index(ic)
                push(a)
                push(b,ib == 0 || explicit && ib == 15)
                push(c,ic == 0 || explicit && ic == 15)
                connect(b,a)
            }
            require(a >= 0 && b >= 0 && c >= 0 && (stride == 4 || maxOf(a,b,c) < 65536))
            connect(c,b)
            connect(a,c)
            output.store(3*i*stride,stride,a)
            output.store((3*i+1)*stride,stride,b)
            output.store((3*i+2)*stride,stride,c)
        }
    }

    private fun attributes(r: Reader,output: ByteArray,version: Int,tail: Int,count: Int,stride: Int) {
        val previous = r.data.copyOfRange(tail,tail+stride)
        val blockSize = minOf(256,8192/stride and 15.inv())
        val planes = ByteArray(4*256)
        for (block in 0 until count step blockSize) {
            val size = minOf(blockSize,count-block)
            val control = if (version == 1) r.reserve(stride/4) else 0
            for (k in 0 until stride step 4) {
                val flags = if (version == 1) r.byte(control+k/4) else 0
                for (lane in 0..3) {
                    val ctrl = (flags ushr (2*lane)) and 3
                    val at = lane*256
                    when (ctrl) {
                        3 -> {
                            val start = r.reserve(size)
                            r.data.copyInto(planes,at,start,start+size)
                        }
                        2 -> planes.fill(0,at,at+size)
                        else -> groups(r,planes,at,size,version,ctrl)
                    }
                }
                val format = if (version == 1) r.byte(tail+stride+k/4) else 0
                val kind = format and 3
                require(kind != 3)
                val bytes = 1 shl kind
                for (lane in 0..3 step bytes) {
                    var value = previous.word(k+lane,bytes)
                    for (n in 0 until size) {
                        val encoded = planes.word(lane*256+n,bytes,256)
                        value = if (kind == 2) value xor encoded.rotateRight(format ushr 4)
                            else value + unzigzag(encoded)
                        output.store((block+n)*stride+k+lane,bytes,value)
                    }
                    previous.store(k+lane,bytes,value)
                }
            }
        }
    }

    private fun groups(r: Reader,planes: ByteArray,at: Int,count: Int,version: Int,control: Int) {
        val groups = (count+15)/16
        val header = r.reserve((groups+3)/4)
        for (group in 0 until groups) {
            val flag = (r.byte(header+group/4) ushr (group%4*2)) and 3
            val bits = if (version == 0) bits0[flag] else bits1[flag+control]
            val offset = at+group*16
            when (bits) {
                0 -> planes.fill(0,offset,offset+16)
                8 -> {
                    val start = r.reserve(16)
                    r.data.copyInto(planes,offset,start,start+16)
                }
                else -> {
                    val mask = (1 shl bits)-1
                    val pos = r.reserve(2*bits)
                    for (n in 0..15) {
                        val shift = if (bits == 1) n%8 else 8-bits-((n*bits)%8)
                        val small = (r.byte(pos+n*bits/8) ushr shift) and mask
                        planes[offset+n] = (if (small == mask) r.next() else small).toByte()
                    }
                }
            }
        }
    }
}
