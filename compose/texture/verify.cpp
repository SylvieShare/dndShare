#include "DndBasis.h"
#include <cstdio>
#include <fstream>
#include <vector>
int main(int argc, char** argv) {
    if (argc != 3) return 2;
    const unsigned sums[2][6] = {{591872,148608,37312,10400,2432,644},{593920,149024,37376,9420,2428,648}};
    for (int i=1; i<argc; ++i) {
        std::ifstream in(argv[i], std::ios::binary);
        std::vector<uint8_t> v((std::istreambuf_iterator<char>(in)), {});
        if (v.empty()) return 3;
        std::vector<uint8_t> buffer(32*32*4);
        for (int level=0;level<6;level++) {
            const unsigned width=32>>level;
            if (!dnd_decode_basis(v.data(),v.size(),level,width,width,buffer.data(),width*width*4)) return 4;
            if (dnd_decode_basis(v.data(),v.size(),level,width+1,width,buffer.data(),width*width*4)) return 5;
            if (dnd_decode_basis(v.data(),v.size()/3,level,width,width,buffer.data(),width*width*4)) return 6;
            unsigned sum=0;
            for (unsigned j=0;j<width*width*4;++j) sum+=buffer[j];
            if (sum != sums[i-1][level]) return 7;
            printf("source=%d level=%d size=%u sum=%u first=%u,%u,%u,%u\n",i,level,width,sum,
                 buffer[0],buffer[1],buffer[2],buffer[3]);
        }
    }
}
