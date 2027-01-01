#!/usr/bin/env python3
"""Build the static Cabo Solto (Caça aos Postos) website into `_site/` (or --out DIR).

Stdlib Python only. Reads the shared group data and kit from the `brand/`
submodule, copies `volta.js`, `volta-ui.js`, and `volta.css` from this repo,
and renders bilingual PT (/) and EN (/en/) pages with strict same-origin CSP.
"""
from __future__ import annotations

import argparse
import datetime as dt
import html
import json
import re
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SITE_SRC = ROOT / "site"
BRAND = ROOT / "brand"
ORIGIN = "https://cabosolto.ocarroeletrico.com"
REPO_URL = "https://github.com/CarregaErvilhas/CaboSolto"
# The newest app: workers/download counts it and sends the browser on to GitHub's
# "latest" release. There is only one per repository: marking an engine release
# (vX.Y.Z) as the latest breaks this link.
APK_URL = "https://download.ocarroeletrico.com/cabosolto.apk"
# Public by design: IndexNow reads /<key>.txt to check who controls the host.
# .github/workflows/pages.yml submits with the same key, and the shared workflow
# reads this file first: with another key it stops before submitting.
INDEXNOW_KEY = "5162276ff8f52857dee877725610e84e"

CSP = (
    "default-src 'none'; "
    "script-src 'self'; "
    "style-src 'self'; "
    "img-src 'self' data:; "
    "font-src 'self'; "
    "connect-src 'self' https://olhaoposto.ocarroeletrico.com https://maptiles.ocarroeletrico.com "
    "https://nominatim.openstreetmap.org; "
    "manifest-src 'self'; "
    "form-action 'none'; "
    "base-uri 'self'"
)

BRAND_FILES = (
    "install.js",
    "vizinho.js",
    "vizinho.css",
    "group.json",
    "fonts/nunito-latin.woff2",
    "fonts/OFL-Nunito.txt",
)
VOLTA_FILES = ("volta.js", "volta-ui.js", "volta.css")
STATIC_FILES = (
    "nominatim.js",
    "streets.js",
    "boot.js",
    "app.js",
    "site.webmanifest",
    "CNAME",
    "robots.txt",
    "llms.txt",
    "og-pt.png",
    "og-en.png",
    "android-map-pt.webp",
    "android-trip-pt.webp",
    "android-send-pt.webp",
    "android-map-en.webp",
    "android-trip-en.webp",
    "android-send-en.webp",
    # Says the Android app may open the links of shared trips (TripLink in its manifest).
    ".well-known/assetlinks.json",
    f"{INDEXNOW_KEY}.txt",
)

CODE_SVG = '<path d="M8 7 3 12l5 5M16 7l5 5-5 5M14 4l-4 16"/>'
LOCK_SVG = '<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5"/>'

T = {
    "pt": {
        "html_lang": "pt-PT",
        "skip": "Saltar para o conteúdo principal",
        "nav_main": "Navegação principal",
        "nav_foot": "Ligações do site e do grupo",
        "nav_game": "Jogar",
        "nav_group": "O grupo",
        "nav_privacy": "Privacidade",
        "lang_label": "Idioma",
        "prefs_btn": "Tema",
        "prefs_label": "Preferências de tema",
        "prefs_title": "Aparência",
        "theme_auto": "Sistema",
        "theme_light": "Claro",
        "theme_dark": "Escuro",
        "brand_sub": "Caça aos Postos",
        "mascot_alt": "O cabo verde-petróleo escuro do Cabo Solto, enrolado, com ar determinado, uma bússola numa mão e um raio amarelo",
        "og_alt": "A mascote do Cabo Solto ao lado da frase «Dá uma volta pelos postos a que falta uma foto.»",
        "home_title": "Cabo Solto — Caça aos Postos",
        "home_desc": "Caça aos Postos: jogo ao ar livre de geocaching elétrico. Escolhe o tempo e recebe uma volta pelos postos sem foto ou por confirmar. #caçaaospostos",
        "home_lead": "Escolhemos postos perto de ti a que falta uma foto ou uma resposta. Vais, vês e contas.",
        "how_h": "Como se joga",
        "how_1": "O Cabo Solto é um jogo ao ar livre de Caça aos Postos, no espírito do geocaching: em vez de uma caixa escondida, procuras um posto de carregamento que ainda ninguém fotografou ou sobre o qual há uma dúvida. Serve para um passeio a pé, uma volta de trotinete ou bicicleta, um peddy-paper em família ou uma tarde de carro.",
        "how_2_a": "Escolhes de onde sais, como vais e quanto tempo tens. No posto, tiras a foto e envias no",
        "how_2_b": "com uma conta gratuita do OpenStreetMap, ou respondes à dúvida no",
        "how_2_c": "Cada foto aprovada dá pontos no",
        "how_2_rank": "ranking do olh'o'posto",
        "how_2_d": "e cada resposta também conta. Se partilhares a tua volta, usa #caçaaospostos.",
        "chat_h": "Jogar com o teu assistente",
        "chat_p": "Preferes jogar a conversar? Junta o ohmigo, grátis para uso pessoal, ao teu assistente de IA (Claude, ChatGPT ou Grok) e pede-lhe uma volta. Ele diz-te a próxima paragem e o que falta lá, uma de cada vez.",
        "chat_cta": "Instalar o ohmigo",
        "ohmigo_url": "https://ohmigo.ocarroeletrico.com/#instalar",
        "oop_rank_url": "https://olhaoposto.ocarroeletrico.com/ranking",
        "noscript": "O planeador de voltas precisa de JavaScript no navegador.",
        "group_title": "O grupo | Cabo Solto — Caça aos Postos",
        "group_desc": "Os sites do grupo O Carro Elétrico: guias, tarifas, postos públicos, fotos da comunidade e Caça aos Postos.",
        "group_bubble": "Saí à solta pelos vizinhos.",
        "group_h1": "Eu marco-te a volta. Para o resto, há vizinhos.",
        "group_lead": "O Cabo Solto faz parte do grupo O Carro Elétrico: projetos comunitários, abertos e gratuitos para quem conduz.",
        "priv_title": "Privacidade | Cabo Solto — Caça aos Postos",
        "priv_desc": "Como o Cabo Solto protege a tua localização: o ponto de partida nunca sai do dispositivo.",
        "priv_h1": "Privacidade",
        "priv_lead": "O planeamento da volta corre todo no teu navegador. O teu ponto de partida nunca chega aos nossos servidores: para desenhar o mapa, só ficam a saber a zona.",
        "priv_items": [
            ("Localização e ponto de partida", "A localização do dispositivo só é pedida quando carregas em «Usar a minha localização» e fica apenas em memória. Não é guardada em localStorage nem incluída na ligação partilhada (#v1=…). Só a app de mapas que escolheres a recebe, se abrires lá a volta toda ou o caminho de regresso."),
            ("Pesquisa de moradas (Nominatim)", "Se escreveres uma terra ou morada, o pedido vai diretamente ao Nominatim do OpenStreetMap (limitado a Portugal, apenas quando submetes). Coordenadas numéricas e ligações do Google Maps são lidas localmente, sem sair do telemóvel."),
            ("Mapa da volta", "Para desenhar as ruas por baixo da volta, o navegador pede ao nosso servidor (maptiles.ocarroeletrico.com) o mapa da zona, sempre em quadrados inteiros com cerca de 15 km de lado, ou maiores numa volta mais longa. Se a volta tocar em mais do que um quadrado, pede-os todos. Assim, o servidor fica a saber a zona da volta, mas não o ponto de partida nem as paragens. Como em qualquer pedido, recebe também o teu endereço IP. Mais ninguém recebe estes pedidos: o mapa é uma cópia nossa do OpenStreetMap. Se o navegador indicar que a poupança de dados está ligada, ou se usares as cores de alto contraste do sistema, não o pedimos e a volta aparece só em esquema."),
            ("Dados dos postos", "A página lê uma lista pública, sem cookies nem identificação: os sítios que precisam de uma foto ou de uma resposta, no olh'o'posto (olhaoposto.ocarroeletrico.com)."),
            ("Armazenamento local (localStorage)", "Guardamos apenas no teu navegador: o progresso e as paragens da última volta e a app de mapas escolhida (oce.volta), a preferência de tema (cabosolto.theme), o aviso de instalação PWA (cabosolto-install) e a rotação do widget de vizinhos (oce.vizinho.*). As páginas não têm cookies nem analítica."),
            ("App para Android", "Para os mapas, os avisos e a volta, a tua posição exata nunca sai do telemóvel: a app descarrega a lista de postos inteira e faz as contas aí. Para desenhar as ruas, pede ao nosso servidor (maptiles.ocarroeletrico.com) o mapa da zona, em quadrados com cerca de 15 km de lado. Podes desligar isso em «Mostrar as ruas». Nada disto precisa de conta, e a app não tem anúncios nem analítica. O ficheiro de instalação está no GitHub, e é lá que a app vê, cerca de uma vez por dia, se há uma versão nova. Quando o descarregas, aqui ou na app, o pedido passa primeiro pelo nosso endereço (download.ocarroeletrico.com), que conta o download e te encaminha para o GitHub. Dessa contagem guardamos, durante três meses, a data e a hora, a versão, o país e se foi a app ou um navegador a pedir. Não guardamos o teu endereço IP nem nada que te identifique."),
            ("App para Android: planear a volta", "É como aqui no site. O ponto de partida fica só na memória da app: não é guardado nem vai no link que partilhares, e só a app de mapas que abrires o recebe, se lá abrires a volta toda ou o caminho de regresso. Se escreveres uma terra ou morada, o telemóvel pergunta diretamente ao Nominatim do OpenStreetMap, só quando carregas em «Jogar»; coordenadas e ligações do Google Maps são lidas no telemóvel. As ruas pedem-se em quadrados inteiros, só os que a volta toca; se tocar em mais de quatro, não se pede nenhum. A app guarda no telemóvel as paragens da última volta e o que já fizeste."),
            ("App para Android: enviar fotos e responder", "Só para enviar fotos e respostas é que precisas de conta, a do OpenStreetMap. Entras no navegador do telemóvel, e a app recebe do olh'o'posto o teu nome e uma chave que só serve para enviar fotos e comentar postos. Guarda-a cifrada no telemóvel, e sair da conta na app apaga-a. Uma resposta é um comentário no posto: pública, com o teu nome no olh'o'posto, e sem a tua posição. Enquanto não a enviares, o que escreveste fica guardado no telemóvel. Se procurares um sítio «Perto de mim» ou perto da foto, o olh'o'posto recebe essa posição arredondada a cerca de 100 m. A app não pede acesso à galeria: só recebe as fotos que escolheres no Android. As caras são procuradas no telemóvel, e é lá que a foto é desfocada e limpa de todos os dados escondidos antes de sair. A data da foto segue à parte e é publicada com ela. A localização também segue, só para a moderação, e nunca é publicada. A partir daí vale a política de privacidade do olh'o'posto (olhaoposto.ocarroeletrico.com/privacidade)."),
        ],
        "app_title": "App para Android | Cabo Solto — Caça aos Postos",
        "app_desc": "Instala a app do Cabo Solto no Android: um mapa dos postos por caçar à tua volta, avisos na estrada, voltas planeadas e o envio de fotos e respostas para o olh'o'posto. Grátis.",
        "app_h1": "A app do Cabo Solto para Android",
        "app_lead": "Mostra os postos por caçar à tua volta, avisa-te quando há um mais à frente na estrada, planeia-te uma volta e envia as tuas fotos e respostas para o olh'o'posto. Grátis e sem anúncios. Só precisas de conta para enviar fotos e respostas.",
        "app_get": "Descarregar a app (APK)",
        "app_needs": "Cerca de 6 MB. Android 10 ou mais recente, com ou sem serviços Google.",
        "app_shot_map": "O mapa da app: as ruas do Porto e os postos por caçar, a laranja os que precisam de foto e a violeta os que precisam de resposta",
        "app_shot_trip": "Uma volta na app: o mapa do Porto com seis paragens numeradas e a lista do que falta em cada uma",
        "app_shot_send": "O envio de fotos na app: o posto escolhido, o que já lá há e o botão para escolher as fotos",
        "app_install_h": "Como se instala",
        "app_install_p": "A app não está na Play Store, por isso o Android pede uma autorização a mais.",
        "app_steps": [
            "No telemóvel, toca em «Descarregar a app (APK)». Se o navegador avisar que o ficheiro pode ser perigoso, confirma que o queres guardar.",
            "Abre o ficheiro descarregado.",
            "Se o Android não deixar instalar, abre as definições que ele propõe, liga «Permitir desta fonte» e volta atrás.",
            "Toca em «Instalar».",
        ],
        "app_install_after": "Depois de instalares, podes desligar outra vez essa autorização.",
        "app_does_h": "O que faz",
        "app_does": [
            "Um mapa à tua volta, de 1 a 50 km, com o posto mais próximo assinalado.",
            "Avisos em silêncio quando há um posto perto ou mais à frente. Escolhes a antecedência e quantos por hora.",
            "Os avisos também aparecem no ecrã do carro, com Android Auto. A app explica como ligar.",
            "Planeia uma volta a pé, de bicicleta ou trotinete, ou motorizada, no tempo que tens. Marcas o que já fizeste e abres o caminho na tua app de mapas.",
            "Partilha voltas com o mesmo link do site. Para abrir uma que te enviaram, toca no link (Android 15 ou mais recente) ou partilha-o com a app.",
            "Responde às perguntas sobre um posto sem sair da app.",
            "Envia fotos para o olh'o'posto: escolhes as que já tiraste e a app mostra-te os postos perto de cada uma.",
            "Desfoca caras e matrículas antes de a foto sair do telemóvel. Sugere as caras; as matrículas marcas tu.",
            "Tocar num aviso abre o posto no olh'o'posto. As fotos são para quando estiveres parado.",
        ],
        "app_update_h": "Como se atualiza",
        "app_update_p": "A partir da versão 0.4, a app avisa-te quando há uma versão nova e, se quiseres, descarrega-a e abre a instalação. Se tens uma versão mais antiga, descarrega a nova aqui e instala-a por cima. As tuas definições ficam.",
        "app_safe_h": "De onde vem o ficheiro",
        "app_safe_p": "Cada versão é compilada no GitHub a partir do código público e assinada com a nossa chave. O Android só aceita atualizações com essa mesma assinatura.",
        "app_versions": "Ver todas as versões",
        "app_privacy": "O que a app faz com a tua localização",
        "app_other_h": "Não queres instalar?",
        "app_other_p": "O jogo também funciona no navegador, em qualquer telemóvel. Para iPhone ainda não há app.",
        "app_other_play": "Jogar no navegador",
        "app_other_icon": "Pôr o site no ecrã principal",
        "app_card_h": "Há uma app para Android",
        "app_card_p": "A app planeia-te a volta, avisa-te quando há um posto por caçar perto de ti ou mais à frente na estrada, e envia as tuas fotos e respostas.",
        "app_card_cta": "Instalar a app",
        "foot_app": "App para Android",
        "foot_code": "Código no GitHub",
        "foot_install": "Instalar app",
        "foot_credit": '© O Carro Elétrico · Dados: <a href="https://olhaoposto.ocarroeletrico.com/">olh\'o\'posto</a>, <a href="https://postos.ocarroeletrico.com/">Postos PT</a>, © <a href="https://www.openstreetmap.org/copyright" rel="noopener">OpenStreetMap</a> contributors · Pistas de <a href="https://umap.openstreetmap.fr/pt-pt/map/caca-aos-postos-de-carregamento_1386222" rel="noopener">Caça aos Postos</a> (Alexandre Moleiro) · Tipo de letra Nunito (<a href="/fonts/OFL-Nunito.txt">SIL OFL 1.1</a>).',
        "install_bar_title": "Cabo Solto como app",
        "install_bar_sub": "No ecrã principal, sem lojas nem downloads.",
        "install_btn": "Instalar",
        "install_later": "Agora não",
        "install_title": "Instalar o Cabo Solto",
        "install_close": "Fechar",
        "install_lede": "Não há nada para descarregar: fica um ícone no ecrã principal e o site abre em ecrã inteiro, como as outras apps.",
        "install_copied": "Copiado",
        "install_copy": "Copiar ligação",
        "install_hints": {
            "ios-safari": '<ol class="install-steps"><li>Toca em Partilhar <svg class="install-glyph" aria-hidden="true"><use href="#i-share"/></svg> na barra do Safari. Se não o vires, toca primeiro em ⋯.</li><li>Escolhe «Adicionar ao ecrã principal».</li><li>Toca em «Adicionar».</li></ol><p class="install-note">Abriste a ligação dentro de outra app? Abre primeiro no Safari e repete.</p>',
            "ios-other": '<ol class="install-steps"><li>Toca em Partilhar <svg class="install-glyph" aria-hidden="true"><use href="#i-share"/></svg> na barra de endereço ou no menu do navegador.</li><li>Escolhe «Adicionar ao ecrã principal» e depois «Adicionar».</li></ol>',
            "in-app": '<p class="install-note">Estás no navegador de outra app, que não instala sites.</p><ol class="install-steps"><li>Toca em ⋯ ou ⋮ e escolhe abrir no navegador (Safari ou Chrome).</li><li>Lá, toca outra vez em «Instalar app».</li></ol><p class="install-copy"><code data-install-url></code> <button class="btn sm" type="button" data-install-copy data-copied="Copiado">Copiar ligação</button><span class="sr-only" role="status" data-install-status></span></p>',
            "android-firefox": '<ol class="install-steps"><li>Toca no menu ⋮ do Firefox.</li><li>Escolhe «Instalar» ou «Adicionar ao ecrã principal».</li><li>Confirma.</li></ol>',
            "samsung": '<ol class="install-steps"><li>Se a barra de endereço mostrar o ícone de instalar, toca nele.</li><li>Senão, abre o menu ≡ e adiciona a página ao ecrã principal.</li></ol>',
            "android": '<ol class="install-steps"><li>Toca no menu do navegador (⋮, em cima à direita).</li><li>Escolhe «Instalar app» ou «Adicionar ao ecrã principal».</li><li>Confirma.</li></ol>',
            "desktop": '<ul class="install-list"><li>Chrome e Edge: clica no ícone de instalar na barra de endereço.</li><li>Safari no Mac: menu Ficheiro → «Adicionar à Dock».</li><li>No telemóvel: abre o site lá e toca em «Instalar app».</li></ul>',
        },
    },
    "en": {
        "html_lang": "en",
        "skip": "Skip to main content",
        "nav_main": "Main navigation",
        "nav_foot": "Site and group links",
        "nav_game": "Play",
        "nav_group": "The group",
        "nav_privacy": "Privacy",
        "lang_label": "Language",
        "prefs_btn": "Theme",
        "prefs_label": "Theme preferences",
        "prefs_title": "Appearance",
        "theme_auto": "System",
        "theme_light": "Light",
        "theme_dark": "Dark",
        "brand_sub": "Caça aos Postos",
        "mascot_alt": "Cabo Solto's dark petrol-teal coiled charging cable, with a determined expression, a compass in one hand and a yellow lightning bolt",
        "og_alt": "Cabo Solto's mascot next to the words “Take a trip past chargers that need a photo.”",
        "home_title": "Cabo Solto — the EV charger photo hunt in Portugal",
        "home_desc": "Caça aos Postos: an outdoor EV geocaching game in Portugal. Pick your time and get a route over chargers needing photos or checks. #caçaaospostos",
        "home_lead": "We pick chargers near you that need a photo or an answer. You go, look and tell us.",
        "how_h": "How to play",
        "how_1": "Cabo Solto is the Caça aos Postos outdoor game, in the spirit of geocaching: instead of a hidden box, you hunt for an EV charging station nobody has photographed yet or one with an open question. Good for a walk, a scooter or bike ride, a family treasure hunt or an afternoon drive.",
        "how_2_a": "Pick where you start, how you travel and how long you have. At the charger, take a photo and send it on",
        "how_2_b": "with a free OpenStreetMap account, or answer the open question on",
        "how_2_c": "Every approved photo earns points in the",
        "how_2_rank": "olh'o'posto ranking",
        "how_2_d": "and every verified answer counts too. Share your trip with #caçaaospostos.",
        "chat_h": "Play with your assistant",
        "chat_p": "Rather play by chatting? Add ohmigo, free for personal use, to your AI assistant (Claude, ChatGPT or Grok) and ask it for a trip. It tells you the next stop and what is needed there, one at a time.",
        "chat_cta": "Install ohmigo",
        "ohmigo_url": "https://ohmigo.ocarroeletrico.com/en#instalar",
        "oop_rank_url": "https://olhaoposto.ocarroeletrico.com/en/ranking",
        "noscript": "The trip planner needs JavaScript enabled in your browser.",
        "group_title": "The group | Cabo Solto — Caça aos Postos",
        "group_desc": "The O Carro Elétrico group sites: guides, tariffs, public chargers, community photos and Caça aos Postos.",
        "group_bubble": "Let loose among the neighbours.",
        "group_h1": "I plan your loop. The neighbours handle the rest.",
        "group_lead": "Cabo Solto is part of the O Carro Elétrico group: open, community-run tools, free for drivers.",
        "priv_title": "Privacy | Cabo Solto — Caça aos Postos",
        "priv_desc": "How Cabo Solto protects your location: your starting point never leaves your device.",
        "priv_h1": "Privacy",
        "priv_lead": "Trip planning runs entirely in your browser. Your starting point never reaches our servers: to draw the map, they only learn the area.",
        "priv_items": [
            ("Location and starting point", "Device location is requested only when you press \"Use my location\" and stays in memory. It is never written to localStorage and never placed in shared links (#v1=…). Only the maps app you choose receives it if you open the full trip or the return leg there."),
            ("Address lookup (Nominatim)", "If you type a town or address, the query goes directly to OpenStreetMap's Nominatim (restricted to Portugal, only on submit). Coordinates and Google Maps links are parsed locally on your device."),
            ("Trip map", "To draw the streets under the trip, your browser asks our server (maptiles.ocarroeletrico.com) for the map of the area, always in whole squares about 15 km wide, or larger for a longer trip. If the trip touches more than one square, it asks for all of them. So the server learns the area of the trip, but not your starting point or the stops. As with any request, it also gets your IP address. No one else gets these requests: the map is our own copy of OpenStreetMap. If your browser says data saver is on, or you use the system's high contrast colours, we do not ask for it and the trip shows as a sketch only."),
            ("Charger lists", "The page fetches one public list with no cookies or tracking: the places that need a photo or an answer, from olh'o'posto (olhaoposto.ocarroeletrico.com)."),
            ("Local storage (localStorage)", "Stored only in your browser: your last trip stops, checkmarks and chosen maps app (oce.volta), theme preference (cabosolto.theme), PWA install dismissal (cabosolto-install), and sibling widget rotation (oce.vizinho.*). The pages have no cookies and no analytics."),
            ("Android app", "For the maps, the alerts and your trip, your exact position never leaves your phone: the app downloads the whole charger list and does the maths there. To draw the streets, it asks our server (maptiles.ocarroeletrico.com) for the map of your area, in squares about 15 km wide. You can turn that off with “Show streets”. None of this needs an account, and the app has no ads or analytics. The install file is on GitHub, and the app checks there about once a day for a new version. When you download it, here or in the app, the request first goes through our own address (download.ocarroeletrico.com), which counts the download and sends you on to GitHub. For that count we keep, for three months, the date and time, the version, the country and whether the app or a browser asked. We don’t keep your IP address or anything that identifies you."),
            ("Android app: planning a trip", "It works as it does on this site. Your starting point is only in the app’s memory: it isn’t saved, it isn’t in the link you share, and only the maps app you open gets it, if you open the whole trip or the way back there. If you type a town or address, your phone asks OpenStreetMap’s Nominatim directly, and only when you press “Play”; coordinates and Google Maps links are read on the phone. Streets are asked for in whole squares, only those the trip touches; if it touches more than four, none are. The app keeps the stops of your last trip on your phone, and what you’ve done so far."),
            ("Android app: sending photos and answers", "Only sending photos and answers needs an account, an OpenStreetMap one. You sign in with your phone’s browser, and olh'o'posto gives the app your name and a key that can only send photos and comment on chargers. The app keeps the key encrypted on your phone, and deletes it when you sign out there. An answer is a comment on the charger: public, under your olh'o'posto name, and without your position. Until you send it, what you wrote is kept on your phone. If you look for a place “Near me” or near the photo, olh'o'posto gets that position rounded to about 100 m. The app doesn’t ask for access to your gallery: it only gets the photos you choose in Android. Faces are looked for on your phone, and that is where the photo is blurred and cleared of all hidden data before it leaves. The photo’s date goes separately, and is published with it. Its location goes too, only for the moderators, and is never published. From there on, olh'o'posto’s privacy policy applies (olhaoposto.ocarroeletrico.com/en/privacy)."),
        ],
        "app_title": "Android app | Cabo Solto — the EV charger photo hunt",
        "app_desc": "Get the Cabo Solto app for Android: a map of the chargers around you that need a photo or an answer, a heads-up on the road, planned trips, and a way to send photos and answers to olh'o'posto. Free.",
        "app_h1": "Cabo Solto for Android",
        "app_lead": "See the chargers around you that need a photo or an answer, get a heads-up when one is ahead, plan a trip, and send your photos and answers to olh'o'posto. Free, with no ads. You only need an account to send photos and answers.",
        "app_get": "Download the app (APK)",
        "app_needs": "About 6 MB. Android 10 or later, with or without Google services.",
        "app_shot_map": "The app’s map: Porto’s streets and the chargers to visit, orange for those that need a photo and violet for those that need an answer",
        "app_shot_trip": "A trip in the app: a map of Porto with six numbered stops, and the list of what each one needs",
        "app_shot_send": "Sending photos in the app: the chosen station, what is already there and the button to choose the photos",
        "app_install_h": "How to install it",
        "app_install_p": "The app isn’t on the Play Store, so Android asks for one extra permission.",
        "app_steps": [
            "On your phone, tap “Download the app (APK)”. If the browser warns that the file might be harmful, confirm that you want to keep it.",
            "Open the downloaded file.",
            "If Android won’t install it, open the settings it offers, turn on “Allow from this source” and go back.",
            "Tap “Install”.",
        ],
        "app_install_after": "Once it’s installed, you can turn that permission off again.",
        "app_does_h": "What it does",
        "app_does": [
            "A map of what’s around you, from 1 to 50 km, with the nearest charger marked.",
            "Silent alerts when a charger is nearby or ahead. You choose how early, and how many an hour.",
            "Alerts show on your car’s screen too, with Android Auto. The app explains how to turn that on.",
            "Plans a trip on foot, by bike or scooter, or by car, in the time you’ve got. Mark what you’ve done, and open the way there in your maps app.",
            "Shares trips with the same link as this site. To open one you were sent, tap the link (Android 15 or later) or share it with the app.",
            "Answers the questions about a charger without leaving the app.",
            "Sends photos to olh'o'posto: choose the ones you have taken, and the app shows the stations near each.",
            "Blurs faces and number plates before the photo leaves your phone. It suggests the faces; number plates you mark yourself.",
            "Tapping an alert opens the charger on olh'o'posto. Photos are for when you’ve parked.",
        ],
        "app_update_h": "How to update it",
        "app_update_p": "From version 0.4, the app tells you when there’s a new version and, if you say yes, downloads it and starts the install. If yours is older, download the new one here and install it over the old one. Your settings stay.",
        "app_safe_h": "Where the file comes from",
        "app_safe_p": "Each version is built on GitHub from the public code and signed with our key. Android only accepts updates with that same signature.",
        "app_versions": "See all versions",
        "app_privacy": "What the app does with your location",
        "app_other_h": "Rather not install it?",
        "app_other_p": "The game also works in the browser, on any phone. There is no iPhone app yet.",
        "app_other_play": "Play in the browser",
        "app_other_icon": "Add the site to your home screen",
        "app_card_h": "There’s an Android app",
        "app_card_p": "The app plans your trip, gives you a heads-up when a charger nearby or ahead needs a photo or an answer, and sends your photos and answers.",
        "app_card_cta": "Get the app",
        "foot_app": "Android app",
        "foot_code": "Code on GitHub",
        "foot_install": "Install app",
        "foot_credit": '© O Carro Elétrico · Data: <a href="https://olhaoposto.ocarroeletrico.com/en/">olh\'o\'posto</a>, <a href="https://postos.ocarroeletrico.com/">Postos PT</a>, © <a href="https://www.openstreetmap.org/copyright" rel="noopener">OpenStreetMap</a> contributors · Leads from <a href="https://umap.openstreetmap.fr/pt-pt/map/caca-aos-postos-de-carregamento_1386222" rel="noopener">Caça aos Postos</a> (Alexandre Moleiro) · Typeface Nunito (<a href="/fonts/OFL-Nunito.txt">SIL OFL 1.1</a>).',
        "install_bar_title": "Cabo Solto as an app",
        "install_bar_sub": "On your home screen, no app store, no download.",
        "install_btn": "Install",
        "install_later": "Not now",
        "install_title": "Install Cabo Solto",
        "install_close": "Close",
        "install_lede": "Nothing to download: you get an icon on your home screen and the site opens full screen, like your other apps.",
        "install_copied": "Copied",
        "install_copy": "Copy link",
        "install_hints": {
            "ios-safari": '<ol class="install-steps"><li>Tap Share <svg class="install-glyph" aria-hidden="true"><use href="#i-share"/></svg> in Safari’s toolbar. If you cannot see it, tap ⋯ first.</li><li>Choose “Add to Home Screen”.</li><li>Tap “Add”.</li></ol><p class="install-note">Opened inside another app? Open in Safari first and try again.</p>',
            "ios-other": '<ol class="install-steps"><li>Tap Share <svg class="install-glyph" aria-hidden="true"><use href="#i-share"/></svg> in the address bar or browser menu.</li><li>Choose “Add to Home Screen”, then “Add”.</li></ol>',
            "in-app": '<p class="install-note">You are in another app’s browser, which cannot install sites.</p><ol class="install-steps"><li>Tap ⋯ or ⋮ and open the page in Safari or Chrome.</li><li>Tap “Install app” again there.</li></ol><p class="install-copy"><code data-install-url></code> <button class="btn sm" type="button" data-install-copy data-copied="Copied">Copy link</button><span class="sr-only" role="status" data-install-status></span></p>',
            "android-firefox": '<ol class="install-steps"><li>Tap Firefox’s ⋮ menu.</li><li>Choose “Install” or “Add to Home screen”.</li><li>Confirm.</li></ol>',
            "samsung": '<ol class="install-steps"><li>If the address bar shows an install icon, tap it.</li><li>Otherwise open the ≡ menu and add the page to the Home screen.</li></ol>',
            "android": '<ol class="install-steps"><li>Tap the browser menu (⋮, top right).</li><li>Choose “Install app” or “Add to Home screen”.</li><li>Confirm.</li></ol>',
            "desktop": '<ul class="install-list"><li>Chrome and Edge: click the install icon in the address bar.</li><li>Safari on Mac: File menu → “Add to Dock”.</li><li>On your phone: open the site there and tap “Install app”.</li></ul>',
        },
    },
}

ROUTES = {
    "home": {"pt": "/", "en": "/en/"},
    "android": {"pt": "/android/", "en": "/en/android/"},
    "group": {"pt": "/grupo/", "en": "/en/group/"},
    "privacy": {"pt": "/privacidade/", "en": "/en/privacy/"},
}


def esc(s: str) -> str:
    return html.escape(s, quote=True)


def jsonld_home(lang: str) -> str:
    t = T[lang]
    data = {
        "@context": "https://schema.org",
        "@type": "WebApplication",
        "name": "Cabo Solto",
        "alternateName": "Caça aos Postos",
        "description": t["home_desc"],
        "url": ORIGIN + ROUTES["home"][lang],
        "inLanguage": t["html_lang"],
        "applicationCategory": "GameApplication",
        "operatingSystem": "Any",
        "isAccessibleForFree": True,
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "EUR"},
        "keywords": (
            "cabo solto, caça aos postos, #caçaaospostos, jogo ao ar livre, geocaching, peddy-paper, carros elétricos, postos de carregamento"
            if lang == "pt"
            else "cabo solto, caça aos postos, #caçaaospostos, outdoor game, geocaching, scavenger hunt, electric cars, EV chargers Portugal"
        ),
        "publisher": {
            "@type": "Organization",
            "name": "O Carro Elétrico",
            "url": "https://ocarroeletrico.com",
        },
    }
    return json.dumps(data, ensure_ascii=False).replace("<", "\\u003c")


def render_install_markup(lang: str) -> str:
    t = T[lang]
    hints = "\n".join(
        f'    <div data-install-hint="{k}" hidden>{v}</div>'
        for k, v in t["install_hints"].items()
    )
    return f"""<div class="install-bar" id="install-bar" data-install-key="cabosolto-install" data-install-defer hidden>
  <img src="/mascot.svg" alt="" width="42" height="48">
  <p><strong>{esc(t["install_bar_title"])}</strong> {esc(t["install_bar_sub"])}</p>
  <button class="btn sm primary" type="button" data-install-open>{esc(t["install_btn"])}</button>
  <button class="install-x" type="button" data-install-dismiss aria-label="{esc(t["install_later"])}">×</button>
</div>
<dialog class="install-dlg" id="install-dialog" closedby="any" aria-labelledby="install-title">
  <svg hidden><symbol id="i-share" viewBox="0 0 24 24"><path d="M12 14V3M8 7l4-4 4 4M7 10H5v11h14V10h-2" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></symbol></svg>
  <div class="install-tile" aria-hidden="true"><img src="/mascot.svg" alt="" width="48" height="55"><span>Cabo Solto</span></div>
  <h2 id="install-title">{esc(t["install_title"])}</h2>
  <p class="install-lede">{esc(t["install_lede"])}</p>
{hints}
  <p class="install-actions"><button class="btn" type="button" data-install-close>{esc(t["install_close"])}</button></p>
</dialog>"""


def render_page(
    *,
    lang: str,
    page_key: str | None,
    title: str,
    description: str,
    body: str,
    extra_css: tuple[str, ...] = (),
    jsonld: str | None = None,
    noindex: bool = False,
    defer_vizinho: bool = False,
) -> str:
    t = T[lang]
    other = "en" if lang == "pt" else "pt"
    pt_path = ROUTES[page_key]["pt"] if page_key else "/"
    en_path = ROUTES[page_key]["en"] if page_key else "/en/"
    cur_path = ROUTES[page_key][lang] if page_key else ""
    canon_html = ""
    if page_key and not noindex:
        canon_html = (
            f'\n<link rel="canonical" href="{ORIGIN}{cur_path}">'
            f'\n<link rel="alternate" hreflang="pt-PT" href="{ORIGIN}{pt_path}">'
            f'\n<link rel="alternate" hreflang="en" href="{ORIGIN}{en_path}">'
            f'\n<link rel="alternate" hreflang="x-default" href="{ORIGIN}{pt_path}">'
        )
    robots_meta = '\n<meta name="robots" content="noindex">' if noindex else ""
    og_url = ORIGIN + (cur_path or "/")
    css_links = "\n".join(f'<link rel="stylesheet" href="{href}">' for href in ("/site.css", "/vizinho.css", *extra_css))
    ld_html = f'\n<script type="application/ld+json">{jsonld}</script>' if jsonld else ""
    body_attr = " data-vizinho-defer" if defer_vizinho else ""

    def nav_item(key: str, label: str) -> str:
        href = ROUTES[key][lang]
        cur = ' aria-current="page"' if page_key == key else ""
        return f'<a href="{href}"{cur}>{esc(label)}</a>'

    pt_cur = ' aria-current="page"' if lang == "pt" else ""
    en_cur = ' aria-current="page"' if lang == "en" else ""
    oop_url = "https://olhaoposto.ocarroeletrico.com/" if lang == "pt" else "https://olhaoposto.ocarroeletrico.com/en/"
    oce_url = "https://ocarroeletrico.com/" if lang == "pt" else "https://ocarroeletrico.com/en/"

    return f"""<!DOCTYPE html>
<html lang="{t["html_lang"]}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="{esc(CSP)}">
<meta name="color-scheme" content="light dark">
<script src="/boot.js"></script>
<title>{esc(title)}</title>
<meta name="description" content="{esc(description)}">{robots_meta}{canon_html}
<meta name="theme-color" content="#0f5c59">
<meta property="og:type" content="website">
<meta property="og:site_name" content="Cabo Solto">
<meta property="og:title" content="{esc(title)}">
<meta property="og:description" content="{esc(description)}">
<meta property="og:url" content="{og_url}">
<meta property="og:image" content="{ORIGIN}/og-{lang}.png">
<meta property="og:image:width" content="1200">
<meta property="og:image:height" content="630">
<meta property="og:image:alt" content="{esc(t["og_alt"])}">
<meta name="twitter:card" content="summary_large_image">
<link rel="icon" href="/mascot.svg" type="image/svg+xml">
<link rel="manifest" href="/site.webmanifest">
{css_links}{ld_html}
</head>
<body{body_attr}>
<a class="skip" href="#main">{esc(t["skip"])}</a>
<header class="site-header">
  <div class="wrap header-inner">
    <a class="brand-link" href="{ROUTES["home"][lang]}">
      <img src="/mascot.svg" alt="" width="40" height="46">
      <span>
        <span class="brand-name">Cabo Solto</span>
        <span class="brand-sub">{esc(t["brand_sub"])}</span>
      </span>
    </a>
    <nav class="main-nav" aria-label="{esc(t["nav_main"])}">
      {nav_item("home", t["nav_game"])}
      {nav_item("group", t["nav_group"])}
      {nav_item("privacy", t["nav_privacy"])}
    </nav>
    <div class="header-controls">
      <div class="lang-switch" role="group" aria-label="{esc(t["lang_label"])}">
        <a href="{pt_path}" hreflang="pt-PT"{pt_cur}>PT</a>
        <a href="{en_path}" hreflang="en"{en_cur}>EN</a>
      </div>
      <button class="prefs-btn" type="button" popovertarget="prefs-pop" aria-label="{esc(t["prefs_label"])}">{esc(t["prefs_btn"])}</button>
    </div>
  </div>
  <div id="prefs-pop" popover="auto">
    <p class="prefs-title">{esc(t["prefs_title"])}</p>
    <div class="prefs-row">
      <button class="prefs-opt" type="button" data-theme-choice="auto" aria-pressed="false">{esc(t["theme_auto"])}</button>
      <button class="prefs-opt" type="button" data-theme-choice="light" aria-pressed="false">{esc(t["theme_light"])}</button>
      <button class="prefs-opt" type="button" data-theme-choice="dark" aria-pressed="false">{esc(t["theme_dark"])}</button>
    </div>
  </div>
</header>
<main id="main" class="wrap">
{body}
</main>
<footer class="site-footer">
  <div class="wrap">
    <nav class="foot-nav" aria-label="{esc(t["nav_foot"])}">
      <a href="{ROUTES["group"][lang]}">{esc(t["nav_group"])}</a>
      <a href="{oce_url}" rel="noopener">ocarroeletrico.com</a>
      <a href="https://postos.ocarroeletrico.com/" rel="noopener">Postos PT</a>
      <a href="{oop_url}" rel="noopener">olh'o'posto</a>
      <a href="{ROUTES["privacy"][lang]}">{esc(t["nav_privacy"])}</a>
      <a href="{REPO_URL}" rel="noopener">{esc(t["foot_code"])}</a>
      <a href="{ROUTES["android"][lang]}">{esc(t["foot_app"])}</a>
      <button class="linkbtn" type="button" data-install-open>{esc(t["foot_install"])}</button>
    </nav>
    <p class="foot-credit">{t["foot_credit"]}</p>
  </div>
</footer>
{render_install_markup(lang)}
<script type="module" src="/app.js"></script>
<script src="/install.js"></script>
<script src="/vizinho.js" data-site="cabosolto" defer></script>
</body>
</html>
"""


def render_home_body(lang: str) -> str:
    t = T[lang]
    oop_url = "https://olhaoposto.ocarroeletrico.com/" if lang == "pt" else "https://olhaoposto.ocarroeletrico.com/en/"
    return f"""  <section class="hero">
    <img class="hero-mascot" src="/mascot.svg" alt="{esc(t["mascot_alt"])}" width="88" height="102">
    <div>
      <h1>Cabo Solto</h1>
      <p class="hero-tagline">{esc(t["brand_sub"])}</p>
      <p class="hero-lead">{esc(t["home_lead"])}</p>
    </div>
  </section>
  <aside class="app-card">
    <p><strong>{esc(t["app_card_h"])}</strong> {esc(t["app_card_p"])}</p>
    <a class="btn primary" href="{ROUTES["android"][lang]}">{esc(t["app_card_cta"])}</a>
  </aside>
  <section class="game-panel" aria-label="Cabo Solto — Caça aos Postos">
    <div id="volta"></div>
    <noscript><p class="note">{esc(t["noscript"])}</p></noscript>
  </section>
  <section class="info-section" aria-labelledby="how-h">
    <h2 id="how-h">{esc(t["how_h"])}</h2>
    <p>{esc(t["how_1"])}</p>
    <p>{esc(t["how_2_a"])} <a href="{oop_url}" rel="noopener">olh'o'posto</a> {esc(t["how_2_b"])} <a href="https://postos.ocarroeletrico.com/confirmar.html" rel="noopener">Postos PT</a>. {esc(t["how_2_c"])} <a href="{t["oop_rank_url"]}" rel="noopener">{esc(t["how_2_rank"])}</a>, {esc(t["how_2_d"])}</p>
    <h2>{esc(t["app_card_h"])}</h2>
    <p>{esc(t["app_card_p"])} <a href="{ROUTES["android"][lang]}">{esc(t["app_card_cta"])}</a></p>
    <h2>{esc(t["chat_h"])}</h2>
    <p>{esc(t["chat_p"])} <a href="{t["ohmigo_url"]}" rel="noopener">{esc(t["chat_cta"])}</a></p>
  </section>"""


def render_group_body(lang: str, group: dict) -> str:
    t = T[lang]
    labels = group["labels"]
    items = []
    for site in group["sites"]:
        sid = site["id"]
        mascot = site["mascot"]
        name = site["name"][lang]
        desc = site["desc"][lang]
        is_private = bool(site["private"])
        note_html = f'\n          <p class="mate-note">{esc(site["note"][lang])}</p>' if "note" in site else ""
        links = []
        if site.get("url"):
            links.append(
                f'<a class="btn primary" href="{esc(site["url"])}" rel="noopener">{esc(labels["open"][lang])} →</a>'
            )
        icon = f'<svg class="g-ico" viewBox="0 0 24 24" aria-hidden="true">{LOCK_SVG if is_private else CODE_SVG}</svg>'
        code_label = labels["private" if is_private else "code"][lang]
        links.append(f'<a class="btn" href="{esc(site["repo"])}" rel="noopener">{icon}{esc(code_label)}</a>')
        items.append(
            f"""      <li class="mate m-{esc(sid)}">
        <div class="mate-pic">
          <img src="/{esc(mascot["file"])}" width="{mascot["width"]:d}" height="{mascot["height"]:d}" loading="lazy" alt="{esc(mascot["alt"][lang])}">
        </div>
        <div class="mate-bubble">
          <p class="mate-host">{esc(site["host"])}</p>
          <h2>{esc(name)}</h2>
          <p>{esc(desc)}</p>{note_html}
          <p class="mate-links">{" ".join(links)}</p>
        </div>
      </li>"""
        )
    return f"""  <section class="g-hero">
    <img class="g-mascot" src="/mascot.svg" alt="{esc(t["mascot_alt"])}" width="112" height="129">
    <div>
      <p class="g-bubble">{esc(t["group_bubble"])}</p>
      <h1>{esc(t["group_h1"])}</h1>
      <p>{esc(t["group_lead"])}</p>
    </div>
  </section>
  <ul class="mates">
{chr(10).join(items)}
  </ul>"""


def render_android_body(lang: str) -> str:
    t = T[lang]
    steps = "\n".join(f"      <li>{esc(x)}</li>" for x in t["app_steps"])
    does = "\n".join(f"      <li>{esc(x)}</li>" for x in t["app_does"])
    return f"""  <section class="info-section">
    <h1>{esc(t["app_h1"])}</h1>
    <p class="hero-lead">{esc(t["app_lead"])}</p>
    <p class="app-get"><a class="btn primary" href="{APK_URL}" rel="noopener">{esc(t["app_get"])}</a></p>
    <p class="app-needs">{esc(t["app_needs"])}</p>
    <div class="app-shots">
      <img src="/android-map-{lang}.webp" alt="{esc(t["app_shot_map"])}" width="660" height="1195">
      <img src="/android-trip-{lang}.webp" alt="{esc(t["app_shot_trip"])}" width="660" height="1195">
      <img src="/android-send-{lang}.webp" alt="{esc(t["app_shot_send"])}" width="660" height="1195">
    </div>
    <h2>{esc(t["app_install_h"])}</h2>
    <p>{esc(t["app_install_p"])}</p>
    <ol>
{steps}
    </ol>
    <p>{esc(t["app_install_after"])}</p>
    <h2>{esc(t["app_does_h"])}</h2>
    <ul>
{does}
    </ul>
    <p><a href="{ROUTES["privacy"][lang]}#android">{esc(t["app_privacy"])}</a></p>
    <h2>{esc(t["app_update_h"])}</h2>
    <p>{esc(t["app_update_p"])}</p>
    <h2>{esc(t["app_safe_h"])}</h2>
    <p>{esc(t["app_safe_p"])} <a href="{REPO_URL}/releases" rel="noopener">{esc(t["app_versions"])}</a></p>
    <h2>{esc(t["app_other_h"])}</h2>
    <p>{esc(t["app_other_p"])}</p>
    <p class="mate-links"><a class="btn" href="{ROUTES["home"][lang]}">{esc(t["app_other_play"])}</a> <button class="btn" type="button" data-install-open>{esc(t["app_other_icon"])}</button></p>
  </section>"""


def render_privacy_body(lang: str) -> str:
    t = T[lang]
    # The app's page links straight to its part.
    anchor = {True: ' id="android"', False: ""}
    apps = ("App para Android", "Android app")
    blocks = "\n".join(f"    <h2{anchor[h in apps]}>{esc(h)}</h2>\n    <p>{esc(p)}</p>" for h, p in t["priv_items"])
    return f"""  <section class="info-section">
    <h1>{esc(t["priv_h1"])}</h1>
    <p class="hero-lead">{esc(t["priv_lead"])}</p>
{blocks}
  </section>"""


def render_404_body() -> str:
    return """  <section class="info-section">
    <h1>404 — Cabo solto fora do mapa</h1>
    <p>Esta página não existe. Volta ao início para planear a tua Caça aos Postos.</p>
    <p>This page does not exist. Head back to the home page to plan your trip.</p>
    <p class="mate-links">
      <a class="btn primary" href="/">Ir para o início (PT)</a>
      <a class="btn" href="/en/">Go home (EN)</a>
    </p>
  </section>"""


def build_sitemap(today: str) -> str:
    entries = []
    for key in ROUTES:
        pt_url = ORIGIN + ROUTES[key]["pt"]
        en_url = ORIGIN + ROUTES[key]["en"]
        for loc in (pt_url, en_url):
            entries.append(
                f"""  <url>
    <loc>{loc}</loc>
    <lastmod>{today}</lastmod>
    <xhtml:link rel="alternate" hreflang="pt-PT" href="{pt_url}"/>
    <xhtml:link rel="alternate" hreflang="en" href="{en_url}"/>
    <xhtml:link rel="alternate" hreflang="x-default" href="{pt_url}"/>
  </url>"""
            )
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" '
        'xmlns:xhtml="http://www.w3.org/1999/xhtml">\n'
        + "\n".join(entries)
        + "\n</urlset>\n"
    )


def validate_out(out: Path) -> list[str]:
    errs: list[str] = []
    inline_script = re.compile(r"<script(?![^>]*\bsrc=)(?![^>]*type=[\"']application/ld\+json[\"'])", re.I)
    inline_style_attr = re.compile(r"\sstyle\s*=", re.I)
    banned_js = re.compile(
        r"\b(innerHTML|outerHTML|insertAdjacentHTML|document\.write|eval)\b|\bnew\s+Function\b|\bFunction\s*\("
    )
    for html_file in sorted(out.rglob("*.html")):
        txt = html_file.read_text(encoding="utf-8")
        rel = html_file.relative_to(out)
        if 'http-equiv="Content-Security-Policy"' not in txt:
            errs.append(f"{rel}: missing CSP meta")
        if inline_script.search(txt):
            errs.append(f"{rel}: inline <script> violates strict script-src 'self'")
        if inline_style_attr.search(txt):
            errs.append(f"{rel}: inline style= attribute violates strict style-src 'self'")
        if txt.count("<main ") != 1:
            errs.append(f"{rel}: must have exactly one <main>")
    key_file = out / f"{INDEXNOW_KEY}.txt"
    if key_file.read_text(encoding="utf-8").strip() != INDEXNOW_KEY:
        errs.append(f"{key_file.name}: content must be the IndexNow key")
    for js_name in ("boot.js", "app.js", "nominatim.js", "streets.js"):
        src = (out / js_name).read_text(encoding="utf-8")
        m = banned_js.search(src)
        if m:
            errs.append(f"{js_name}: disallowed JS sink {m.group(0)!r}")
    return errs


PROTECTED_DIRS = (
    ROOT / "site",
    ROOT / "brand",
    ROOT / "scripts",
    ROOT / "test",
    ROOT / ".git",
    ROOT / ".github",
)


def safe_out_dir(out: Path) -> Path | None:
    resolved = out.resolve()
    if resolved == ROOT or resolved in ROOT.parents:
        return None
    for protected in PROTECTED_DIRS:
        p = protected.resolve()
        if resolved == p or p in resolved.parents:
            return None
    return resolved


def build(out: Path, check: bool) -> int:
    safe = safe_out_dir(out)
    if safe is None:
        print(f"error: refusing to overwrite source or checkout directory: {out}", file=sys.stderr)
        return 1
    out = safe

    group_path = BRAND / "group.json"
    if not group_path.is_file():
        print("error: brand/ submodule is empty; run git submodule update --init", file=sys.stderr)
        return 1
    group = json.loads(group_path.read_text(encoding="utf-8"))
    if group.get("schema") != 1:
        print(f"error: unsupported brand/group.json schema {group.get('schema')}", file=sys.stderr)
        return 1

    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)

    # Brand kit files + mascots
    (out / "grupo").mkdir(parents=True)
    for svg in sorted((BRAND / "grupo").glob("*.svg")):
        shutil.copy2(svg, out / "grupo" / svg.name)
    for rel in BRAND_FILES:
        dst = out / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(BRAND / rel, dst)
    shutil.copy2(BRAND / "grupo" / "cabosolto.svg", out / "mascot.svg")

    # Shared game engine/UI/CSS from repo root
    for rel in VOLTA_FILES:
        shutil.copy2(ROOT / rel, out / rel)

    # Static site assets
    for rel in STATIC_FILES:
        (out / rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(SITE_SRC / rel, out / rel)

    # site.css + per-site group colours from brand/group.json (no inline styles)
    colour_rules = "\n".join(
        f".m-{s['id']} {{ --c: {s['colour']}; }}" for s in group["sites"]
    )
    css = (SITE_SRC / "site.css").read_text(encoding="utf-8") + "\n/* Group colours from brand/group.json */\n" + colour_rules + "\n"
    (out / "site.css").write_text(css, encoding="utf-8")

    # Pages (PT and EN)
    pages = [
        (
            out / "index.html",
            render_page(
                lang="pt",
                page_key="home",
                title=T["pt"]["home_title"],
                description=T["pt"]["home_desc"],
                body=render_home_body("pt"),
                extra_css=("/volta.css",),
                jsonld=jsonld_home("pt"),
                defer_vizinho=True,
            ),
        ),
        (
            out / "en" / "index.html",
            render_page(
                lang="en",
                page_key="home",
                title=T["en"]["home_title"],
                description=T["en"]["home_desc"],
                body=render_home_body("en"),
                extra_css=("/volta.css",),
                jsonld=jsonld_home("en"),
                defer_vizinho=True,
            ),
        ),
        (
            out / "android" / "index.html",
            render_page(
                lang="pt",
                page_key="android",
                title=T["pt"]["app_title"],
                description=T["pt"]["app_desc"],
                body=render_android_body("pt"),
                defer_vizinho=True,
            ),
        ),
        (
            out / "en" / "android" / "index.html",
            render_page(
                lang="en",
                page_key="android",
                title=T["en"]["app_title"],
                description=T["en"]["app_desc"],
                body=render_android_body("en"),
                defer_vizinho=True,
            ),
        ),
        (
            out / "grupo" / "index.html",
            render_page(
                lang="pt",
                page_key="group",
                title=T["pt"]["group_title"],
                description=T["pt"]["group_desc"],
                body=render_group_body("pt", group),
            ),
        ),
        (
            out / "en" / "group" / "index.html",
            render_page(
                lang="en",
                page_key="group",
                title=T["en"]["group_title"],
                description=T["en"]["group_desc"],
                body=render_group_body("en", group),
            ),
        ),
        (
            out / "privacidade" / "index.html",
            render_page(
                lang="pt",
                page_key="privacy",
                title=T["pt"]["priv_title"],
                description=T["pt"]["priv_desc"],
                body=render_privacy_body("pt"),
            ),
        ),
        (
            out / "en" / "privacy" / "index.html",
            render_page(
                lang="en",
                page_key="privacy",
                title=T["en"]["priv_title"],
                description=T["en"]["priv_desc"],
                body=render_privacy_body("en"),
            ),
        ),
        (
            out / "404.html",
            render_page(
                lang="pt",
                page_key=None,
                title="404 | Cabo Solto",
                description="Página não encontrada.",
                body=render_404_body(),
                noindex=True,
            ),
        ),
    ]
    for path, content in pages:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")

    today = dt.date.today().isoformat()
    (out / "sitemap.xml").write_text(build_sitemap(today), encoding="utf-8")

    if check:
        errs = validate_out(out)
        if errs:
            for e in errs:
                print(f"error: {e}", file=sys.stderr)
            return 1
        print(f"ok: built and validated {len(pages)} pages in {out}")
    else:
        print(f"ok: built {len(pages)} pages in {out}")
    return 0


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser(description="Build the Cabo Solto static site.")
    ap.add_argument("--out", default="_site", help="Output directory (default: _site)")
    ap.add_argument("--check", action="store_true", help="Validate generated HTML/JS against CSP and markup rules")
    args = ap.parse_args(argv)
    out = Path(args.out)
    if not out.is_absolute():
        out = ROOT / out
    return build(out, args.check)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
