/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

// returns [name, href] per breadcrumb; href is null for the active item, the page title the skin prints last
def breadcrumbs(String page) {
    def html = new File(basedir, "target/site/${page}.html").getText('UTF-8')
    assert html.contains('<ul class="breadcrumb">') : "no breadcrumb list in ${page}.html"
    def list = (html =~ /(?s)<ul class="breadcrumb">(.*?)<\/ul>/)[0][1]
    (list =~ /<li(?: class="active")?>(?:<a href="([^"]*)">)?([^<]+)/).collect { [it[2].trim(), it[1]] }
}

// a page in no menu keeps only the declared breadcrumbs
assert breadcrumbs('index') == [['Declared', 'https://example.org/'], ['Home', null]]

// the menu, then every menu item that contains the page, after the declared breadcrumbs;
// the page's own menu item is left out, so 'Usage Guide' never appears
def guides = breadcrumbs('guides/index')
assert guides*.getAt(0) == ['Declared', 'Documentation', 'Guides']
assert guides[0][1] == 'https://example.org/'

def usage = breadcrumbs('guides/usage')
assert usage*.getAt(0) == ['Declared', 'Documentation', 'Guides', 'Usage']
assert usage[0][1] == 'https://example.org/'
assert usage[2][1] == '../guides/index.html'
