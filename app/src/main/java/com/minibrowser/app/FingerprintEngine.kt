package com.minibrowser.app

object FingerprintEngine {
    fun generateScript(p: AntiDetectProfile): String {
        val tzJs = if (p.timezone != "Based on IP" && p.timezone != "System") """
            const origDTF = Intl.DateTimeFormat;
            Intl.DateTimeFormat = function(locales, options) {
                options = options || {};
                options.timeZone = '${p.timezone}';
                return new origDTF(locales, options);
            };
            Intl.DateTimeFormat.prototype = origDTF.prototype;
        """ else ""

        val geoJs = if (p.geolocation == "Block") """
            navigator.geolocation.getCurrentPosition = function(s, e) { if(e) e({code:1,message:"Denied"}); };
            navigator.geolocation.watchPosition = function(s, e) { if(e) e({code:1,message:"Denied"}); };
        """ else ""

        val rtcJs = when(p.webrtc) {
            "Off" -> """
                window.RTCPeerConnection = function() { throw new Error('WebRTC Disabled'); };
                window.webkitRTCPeerConnection = window.RTCPeerConnection;
            """
            "Altered" -> """
                const origRTC = window.RTCPeerConnection;
                window.RTCPeerConnection = function(...args) {
                    const pc = new origRTC(...args);
                    const origOffer = pc.createOffer;
                    pc.createOffer = function(...oargs) {
                        return origOffer.apply(pc, oargs).then(offer => {
                            offer.sdp = offer.sdp.replace(/IP4 [0-9.]+/g, 'IP4 10.0.0.1');
                            return offer;
                        });
                    };
                    return pc;
                };
                window.webkitRTCPeerConnection = window.RTCPeerConnection;
            """
            else -> ""
        }

        val canvasJs = if (p.canvasNoise) """
            const origToDataURL = HTMLCanvasElement.prototype.toDataURL;
            HTMLCanvasElement.prototype.toDataURL = function(type, quality) {
                const ctx = this.getContext('2d');
                if (ctx) {
                    const img = ctx.getImageData(0, 0, this.width, this.height);
                    for (let i = 0; i < img.data.length; i += 4) {
                        img.data[i] = Math.max(0, Math.min(255, img.data[i] + (Math.random() * 4 - 2)));
                    }
                    ctx.putImageData(img, 0, 0);
                }
                return origToDataURL.apply(this, arguments);
            };
        """ else ""

        val webglJs = if (p.webglNoise) """
            const origGetParameter = WebGLRenderingContext.prototype.getParameter;
            WebGLRenderingContext.prototype.getParameter = function(param) {
                if (param === 37445) return 'Intel Inc.';
                if (param === 37446) return 'Intel Iris OpenGL Engine';
                return origGetParameter.apply(this, arguments);
            };
        """ else ""

        val audioJs = if (p.audioNoise) """
            const origGetChannelData = AudioBuffer.prototype.getChannelData;
            AudioBuffer.prototype.getChannelData = function(...args) {
                const data = origGetChannelData.apply(this, args);
                for (let i = 0; i < data.length; i++) {
                    data[i] += (Math.random() - 0.5) * 0.0001;
                }
                return data;
            };
        """ else ""

        return """
            (function() {
                if (window.__antiDetectApplied) return; window.__antiDetectApplied = true;
                
                try {
                    Object.defineProperty(navigator, 'hardwareConcurrency', { get: () => ${p.cores} });
                    Object.defineProperty(navigator, 'deviceMemory', { get: () => ${p.ram} });
                    Object.defineProperty(screen, 'width', { get: () => ${p.width} });
                    Object.defineProperty(screen, 'height', { get: () => ${p.height} });
                    Object.defineProperty(screen, 'availWidth', { get: () => ${p.width} });
                    Object.defineProperty(screen, 'availHeight', { get: () => ${p.height} });
                    Object.defineProperty(navigator, 'language', { get: () => '${p.locale}' });
                    Object.defineProperty(navigator, 'languages', { get: () => ['${p.locale}', 'en'] });
                } catch(e) {}
                
                $tzJs
                $geoJs
                $rtcJs
                $canvasJs
                $webglJs
                $audioJs
            })();
        """.trimIndent()
    }
}
